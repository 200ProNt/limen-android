package app.limen.chat.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.limen.chat.LimenApp
import app.limen.chat.database.Chat
import app.limen.chat.inference.Turn
import app.limen.chat.networking.Endpoint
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
    val checking: Boolean = false,
    val error: String? = null,
)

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
    val preferredModel = MutableStateFlow("")
    val busy = MutableStateFlow(false)
    val notice = MutableStateFlow<String?>(null)

    fun select(id: Long?) { saved["chat"] = id }

    fun newChat() = action {
        val model = modelFor(null, connection.value.models, preferredModel.value)
        select(dao.insertChat(Chat(model = model)))
    }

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

    fun refresh(force: Boolean = false) {
        val profile = settings.value
        if (profile.host.isBlank()) return
        if (check?.isActive == true && !force) return
        check?.cancel()
        val previous = connection.value.takeIf { it.endpoint == profile.endpoint() } ?: Connection(profile.endpoint())
        connection.value = previous.copy(checking = true, error = null)
        check = viewModelScope.launch {
            try {
                val models = app.api.models(profile.endpoint(), app.settings.credentials(profile))
                connection.value = Connection(profile.endpoint(), models, online = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                connection.value = previous.copy(online = false, checking = false, error = error.userMessage())
            }
        }
    }

    fun saveSettings(profile: Settings, key: String, removeKey: Boolean, done: () -> Unit) = action {
        val endpointChanged = profile.endpoint() != settings.value.endpoint()
        app.settings.save(profile, key, removeKey)
        if (endpointChanged) {
            check?.cancel()
            connection.value = Connection()
            preferredModel.value = ""
        }
        if (endpointChanged || key.isNotBlank() || removeKey || !connection.value.online) refresh(force = true)
        done()
    }

    fun saveMemory(id: Long?, text: String, done: () -> Unit) = action {
        app.memory.save(id, text)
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
        busy.value = true
        generation = viewModelScope.launch {
            try {
                initialized.await()
                val credentials = app.settings.credentials(profile)
                app.inference.run(chatId, profile, credentials, model, turn) { newId ->
                    if (selected.value == chatId) select(newId)
                    onStored(newId)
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

