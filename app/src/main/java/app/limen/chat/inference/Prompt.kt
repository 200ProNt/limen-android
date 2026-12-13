package app.limen.chat.inference

import app.limen.chat.database.Memory
import app.limen.chat.database.Message
import app.limen.chat.networking.CompletionRequest
import app.limen.chat.networking.PromptMessage
import app.limen.chat.settings.Settings

internal fun composePrompt(
    settings: Settings,
    model: String,
    history: List<Message>,
    current: String,
    memories: List<Memory>,
): CompletionRequest {
    val profile = listOf("Твоё имя — ${settings.name}.", settings.systemPrompt.trim())
        .filter(String::isNotEmpty).joinToString("\n\n")
    val currentMessage = PromptMessage("user", current)
    var remaining = settings.context.toLong() - settings.maxTokens - cost(profile) - cost(current) - 16
    require(remaining >= 0) { "Сообщение и системный промпт не помещаются в лимит контекста." }

    val memorySection = StringBuilder()
    if (settings.useMemory) {
        for (memory in memories) {
            val text = "\n• " + memory.content
            val header = if (memorySection.isEmpty()) "\n\nСохранённые пользователем факты:" else ""
            val size = cost(header + text)
            if (size > remaining) continue
            remaining -= size
            memorySection.append(header).append(text)
        }
    }

    val recent = mutableListOf<PromptMessage>()
    var turn = mutableListOf<PromptMessage>()
    var usedTurns = 0
    for (message in history.asReversed()) {
        if (usedTurns >= settings.history) break
        if (message.role == "assistant" && message.content.isNotBlank()) {
            turn.add(PromptMessage(message.role, message.content))
        }
        if (message.role == "user") {
            turn.add(PromptMessage(message.role, message.content))
            val size = turn.sumOf { cost(it.content) }
            if (size > remaining) break
            recent.addAll(turn)
            remaining -= size
            usedTurns++
            turn = mutableListOf()
        }
    }

    return CompletionRequest(
        model, listOf(PromptMessage("system", profile + memorySection)) + recent.asReversed() + currentMessage,
        settings.temperature, settings.topP, settings.maxTokens,
    )
}

// shortcut: estimate the context conservatively from UTF-8 bytes until model tokenization is available.
private fun cost(text: String): Long = text.toByteArray(Charsets.UTF_8).size.toLong() + 8

