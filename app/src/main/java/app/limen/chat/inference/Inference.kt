package app.limen.chat.inference

import androidx.room.withTransaction
import app.limen.chat.database.Chat
import app.limen.chat.database.ChatDatabase
import app.limen.chat.database.Message
import app.limen.chat.memory.MemoryRepository
import app.limen.chat.networking.ApiException
import app.limen.chat.networking.LmStudioApi
import app.limen.chat.networking.Usage
import app.limen.chat.networking.userMessage
import app.limen.chat.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

sealed interface Turn {
    data class Send(val text: String) : Turn
    data class Edit(val userId: Long, val text: String) : Turn
    data class Retry(val assistantId: Long) : Turn
}

class Inference(
    private val database: ChatDatabase,
    private val memory: MemoryRepository,
    private val api: LmStudioApi,
    private val now: () -> Long,
) {
    private val dao = database.chats()

    suspend fun run(
        chatId: Long?,
        settings: Settings,
        key: String,
        model: String,
        turn: Turn,
        effort: String? = null,
        projectId: Long? = null,
        onStored: (Long) -> Unit,
    ) {
        require(model.isNotBlank()) { "Выбери модель в верхней панели." }
        settings.endpoint().url("models")
        val scope = if (chatId == null) projectId else dao.chat(chatId)?.projectId
        val project = scope?.let { checkNotNull(dao.project(it)) { "Проект удалён." } }
        val facts = if (settings.useMemory) memory.forPrompt(scope) else emptyList()
        val profile = if (project == null) settings else settings.copy(
            systemPrompt = "${settings.systemPrompt}\nПроект: ${project.name}\n${project.instructions}".trim()
        )
        val question = when (turn) {
            is Turn.Send -> turn.text
            is Turn.Edit -> turn.text
            is Turn.Retry -> dao.transcript(checkNotNull(chatId)).lastOrNull { it.id < turn.assistantId && it.role == "user" }?.content.orEmpty()
        }
        val passages = if (project != null) dao.projectContext(project, chatId, question, settings.history) else emptyList()
        lateinit var assistant: Message
        lateinit var prompt: app.limen.chat.networking.CompletionRequest
        var persisted = false
        val content = StringBuilder()
        val reasoning = StringBuilder()
        var usage: Usage? = null
        var started = 0L
        var status = "stopped"
        var issue = ""

        fun snapshot(state: String) = assistant.copy(
            content = content.toString(),
            searchContent = content.toString().lowercase(),
            reasoning = reasoning.toString(),
            status = state,
            issue = issue,
            elapsedMs = (now() - started).takeIf { started > 0L && it >= 0L },
            promptTokens = usage?.prompt,
            completionTokens = usage?.completion,
            totalTokens = usage?.total,
        )

        try {
            // Complete the commit and capture the message ID before cancellation can interrupt cleanup.
            withContext(NonCancellable) {
                database.withTransaction {
                    val chat = chatId?.let { checkNotNull(dao.chat(it)) { "Чат уже удалён." } }
                    check(chat == null || chat.projectId == scope) { "Чат перемещён. Повтори запрос." }
                    val messages = chat?.let { dao.transcript(it.id) }.orEmpty()
                    val original = when (turn) {
                        is Turn.Send -> null
                        is Turn.Edit -> messages.find { it.role == "user" && it.id == turn.userId }
                        is Turn.Retry -> {
                            val index = messages.indexOfFirst { it.role == "assistant" && it.id == turn.assistantId }
                            messages.take(index.coerceAtLeast(0)).lastOrNull { it.role == "user" }
                        }
                    }
                    check(turn is Turn.Send || original != null) { "Сообщение уже недоступно." }
                    val input = when (turn) {
                        is Turn.Send -> turn.text
                        is Turn.Edit -> turn.text
                        is Turn.Retry -> checkNotNull(original).content
                    }.trim()
                    require(input.isNotEmpty()) { "Введи сообщение." }
                    val history = if (original == null) messages else messages.takeWhile { it.id != original.id }
                    prompt = composePrompt(profile, model, history, input, facts, passages).copy(reasoning_effort = effort)

                    val id = chat?.id ?: dao.insertChat(Chat(model = model, projectId = scope))
                    if (original == null) {
                        dao.insertMessage(Message(chatId = id, role = "user", content = input))
                    } else {
                        dao.truncate(id, original.id)
                        if (turn is Turn.Edit) {
                            dao.updateMessage(original.copy(content = input, searchContent = input.lowercase()))
                        }
                    }
                    if (messages.isEmpty()) {
                        val title = input.lineSequence().first().trim().take(55)
                        dao.rename(id, title.ifBlank { "Новый чат" })
                    }
                    dao.model(id, model)
                    dao.touch(id, System.currentTimeMillis())
                    assistant = Message(chatId = id, role = "assistant", content = "", model = model, status = "streaming")
                    assistant = assistant.copy(id = dao.insertMessage(assistant))
                }
                persisted = true
                onStored(assistant.chatId)
            }
            started = now()
            var lastWrite = started - 180
            api.stream(settings.endpoint(), key, prompt).collect { delta ->
                content.append(delta.content)
                reasoning.append(delta.reasoning)
                delta.usage?.let { latest ->
                    usage = Usage(latest.prompt ?: usage?.prompt, latest.completion ?: usage?.completion, latest.total ?: usage?.total)
                }
                if (now() - lastWrite >= 180) {
                    dao.updateMessage(snapshot("streaming"))
                    lastWrite = now()
                }
            }
            if (content.isBlank()) throw ApiException(null, "Модель завершила поток без текста ответа.")
            status = "complete"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!persisted) throw error
            status = "error"
            issue = error.userMessage()
            throw error
        } finally {
            if (persisted) withContext(NonCancellable) { dao.updateMessage(snapshot(status)) }
        }
    }
}
