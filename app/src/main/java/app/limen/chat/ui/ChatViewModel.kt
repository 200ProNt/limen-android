package app.limen.chat.ui

import android.app.Application
import android.net.Uri
import app.limen.chat.database.exportBackup
import app.limen.chat.database.importBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.limen.chat.LimenApp
import app.limen.chat.database.Chat
import app.limen.chat.database.Project
import app.limen.chat.memory.extractFact
import app.limen.chat.inference.Turn
import app.limen.chat.networking.Endpoint
import app.limen.chat.networking.ReasoningModes
import app.limen.chat.networking.ProbeStage
import app.limen.chat.networking.probeError
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.update
import app.limen.chat.networking.userMessage
import app.limen.chat.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Connection(
    val endpoint: Endpoint? = null,
    val models: List<String> = emptyList(),
    val online: Boolean = false,
    val modes: Map<String, ReasoningModes> = emptyMap(),
    val stage: ProbeStage? = null,
    val error: String? = null,
) {
    val checking get() = stage != null
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as LimenApp
    private val dao = app.database.chats()
    private val initialized = viewModelScope.async { dao.recoverInterrupted() }
    private var generation: Job? = null
    private var check: Job? = null

    val settings = app.settings.data
    val hasKey: Boolean get() = app.settings.hasKey
    val selected = saved.getStateFlow<Long?>("chat", null)
    private var learning: Job? = null
    val projects = dao.projects().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val projectId = saved.getStateFlow<Long?>("project", null)
    val query = MutableStateFlow("")
    val chats = dao.chats().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val matches = query.flatMapLatest {
        if (it.isBlank()) dao.chats() else dao.search(it.trim().lowercase())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())
    val messages = selected.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else dao.messages(id)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val memories = app.memory.items.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())
    val connection = MutableStateFlow(Connection())
    val reasoning = MutableStateFlow<Map<String, String>>(emptyMap())
    val preferredModel = MutableStateFlow("")
    val busy = MutableStateFlow(false)
    val notice = MutableStateFlow<String?>(null)

    val transferring = MutableStateFlow(false)

    fun transfer(uri: Uri, restoring: Boolean) {
        if (transferring.value) return
        transferring.value = true
        viewModelScope.launch {
            try {
                initialized.await()
                notice.value = withContext(Dispatchers.IO) {
                    val files = app.contentResolver
                    if (restoring) {
                        checkNotNull(files.openInputStream(uri)).use { app.database.importBackup(it) }
                    } else {
                        checkNotNull(files.openOutputStream(uri, "wt")).use { app.database.exportBackup(it) }
                        "Копия чатов и памяти сохранена"
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice.value = if (restoring) "Не удалось импортировать. Проверь файл копии Limen."
                    else "Не удалось сохранить копию. Проверь место и доступ к файлу."
            } finally {
                transferring.value = false
            }
        }
    }

    fun select(id: Long?) { saved["chat"] = id }

    fun openProject(id: Long?) {
        saved["project"] = id
        query.value = ""
        select(null)
    }

    fun saveProject(project: Project) = action {
        require(project.name.isNotBlank())
        if (project.id == 0L) openProject(dao.insertProject(project)) else dao.updateProject(project)
    }

    fun deleteProject(id: Long) = action {
        check(!busy.value) { "Останови генерацию перед удалением проекта." }
        learning?.cancel()
        dao.deleteProject(id)
        if (projectId.value == id) openProject(null)
    }

    fun move(chat: Chat, destination: Long?) = action {
        check(!busy.value) { "Останови генерацию перед переносом." }
        dao.move(chat.id, destination)
        if (selected.value == chat.id) select(null)
    }

    fun newChat() = action {
        val model = modelFor(null, connection.value.models, preferredModel.value)
        select(dao.insertChat(Chat(model = model, projectId = projectId.value)))
    }

    fun pin(chat: Chat) = action { dao.pin(chat.id, !chat.pinned) }

    fun rename(id: Long, name: String) = action {
        val title = name.trim().take(100)
        require(title.isNotEmpty()) { "Введи название чата." }
        dao.rename(id, title)
    }

    fun delete(id: Long) = action {
        check(!busy.value) { "Останови генерацию перед удалением чата." }
        dao.deleteChat(id)
        if (selected.value == id) select(null)
    }

    fun selectModel(model: String) = action {
        check(!busy.value) { "Останови генерацию перед сменой модели." }
        preferredModel.value = model
        selected.value?.let { dao.model(it, model) }
    }

    fun modelFor(chat: Chat?, available: List<String>, preferred: String): String {
        if (chat != null && chat.model.isNotBlank()) return chat.model
        return preferred.takeIf { it in available } ?: available.firstOrNull().orEmpty()
    }

    fun chooseReasoning(model: String, option: String) {
        val modes = connection.value.modes[model] ?: return
        if (!busy.value && option in modes.options) reasoning.update { it + (model to option) }
    }

    fun refresh(force: Boolean = false) {
        val profile = settings.value
        if (profile.host.isBlank()) return
        if (check?.isActive == true && !force) return
        check?.cancel()
        val previous = connection.value.takeIf { it.endpoint == profile.endpoint() } ?: Connection(profile.endpoint())
        connection.value = previous.copy(stage = ProbeStage.START, error = null)
        check = viewModelScope.launch {
            try {
                val key = app.settings.credentials(profile)
                val models = app.api.models(profile.endpoint(), key) { stage ->
                    connection.update { if (isActive && it.checking) it.copy(stage = stage) else it }
                }
                val online = Connection(profile.endpoint(), models, online = true, modes = previous.modes.filterKeys { it in models })
                connection.value = online
                if (models.isNotEmpty() && (force || models != previous.models || !previous.online)) {
                    // OpenAI-compatible servers may omit the optional LM Studio catalogue.
                    val modes = try {
                        app.api.reasoningModes(profile.endpoint(), key)
                    } catch (_: java.io.IOException) {
                        emptyMap()
                    }
                    connection.value = online.copy(modes = modes.filterKeys { it in models })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val stage = connection.value.stage ?: ProbeStage.START
                connection.value = previous.copy(online = false, stage = null, error = profile.endpoint().probeError(stage, error))
            }
        }
    }

    fun saveSettings(profile: Settings, key: String, removeKey: Boolean, done: () -> Unit) = action {
        val endpointChanged = profile.endpoint() != settings.value.endpoint()
        if (endpointChanged || !profile.autoMemory || !profile.useMemory) learning?.cancel()
        app.settings.save(profile, key, removeKey)
        if (endpointChanged) {
            check?.cancel()
            connection.value = Connection()
            preferredModel.value = ""
            reasoning.value = emptyMap()
        }
        if (endpointChanged || key.isNotBlank() || removeKey || !connection.value.online) refresh(force = true)
        done()
    }

    fun saveMemory(id: Long?, text: String, done: () -> Unit) = action {
        app.memory.save(id, text, projectId.value)
        done()
    }

    fun deleteMemory(id: Long) = action { app.memory.delete(id) }

    fun generate(turn: Turn, model: String, onStored: (Long) -> Unit = {}) {
        if (busy.value) return
        val profile = settings.value
        val chatId = selected.value
        if (profile.host.isBlank() || model.isBlank()) {
            notice.value = if (profile.host.isBlank()) "Сначала укажи адрес LM Studio в настройках."
            else "Проверь подключение и выбери модель."
            return
        }
        val effort = connection.value.modes[model]?.effort(reasoning.value[model])
        learning?.cancel()
        val project = projectId.value
        busy.value = true
        generation = viewModelScope.launch {
            try {
                initialized.await()
                val credentials = app.settings.credentials(profile)
                var stored = chatId
                app.inference.run(chatId, profile, credentials, model, turn, effort, project) { newId ->
                    stored = newId
                    if (selected.value == chatId && projectId.value == project) select(newId)
                    onStored(newId)
                }
                val input = when (turn) {
                    is Turn.Send -> turn.text
                    is Turn.Edit -> turn.text
                    is Turn.Retry -> null
                }
                if (input != null && settings.value == profile && profile.useMemory && profile.autoMemory) {
                    val modes = connection.value.modes[model]
                    learning = viewModelScope.launch {
                        try {
                            val fact = app.api.extractFact(profile.endpoint(), credentials, model, input, modes?.effort("off"))
                            if (fact != null && settings.value == profile) {
                                val id = app.database.memories().rememberOnce(fact, System.currentTimeMillis(), project, checkNotNull(stored))
                                if (id > 0) notice.value = if (project == null) "Сохранено в памяти" else "Сохранено в памяти проекта"
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            notice.value = "Не удалось обновить память. Ответ сохранён."
                        }
                    }
                }
                if (connection.value.endpoint == profile.endpoint()) {
                    connection.value = connection.value.copy(online = true, error = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (error is java.io.IOException) refresh()
                notice.value = error.userMessage()
            } finally {
                busy.value = false
            }
        }
        generation?.invokeOnCompletion { busy.value = false }
    }

    fun stop() { generation?.cancel() }

    private fun action(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice.value = error.userMessage()
            }
        }
    }
}
