package app.limen.chat.inference

import app.limen.chat.database.Memory
import app.limen.chat.database.Message
import app.limen.chat.settings.Settings
import org.junit.Assert.*
import org.junit.Test

class PromptTest {
    @Test fun assemblesLatestTurnsWithMemoryAndNoReasoning() {
        val history = listOf(
            Message(chatId = 1, role = "user", content = "old user"),
            Message(chatId = 1, role = "assistant", content = "old answer"),
            Message(chatId = 1, role = "user", content = "recent user"),
            Message(chatId = 1, role = "assistant", content = "recent answer", reasoning = "hidden"),
        )
        val prompt = composePrompt(
            Settings(history = 1, systemPrompt = "Special instruction"),
            "model", history, "current", listOf(Memory(content = "likes cats")),
        )
        assertEquals(listOf("system", "user", "assistant", "user"), prompt.messages.map { it.role })
        assertEquals(listOf("recent user", "recent answer", "current"), prompt.messages.drop(1).map { it.content })
        assertTrue(prompt.messages.first().content.contains("likes cats"))
        assertTrue(prompt.messages.first().content.contains("Special instruction"))
    }

    @Test fun skipsOverBudgetMemoryAndCanDisableHistoryAndMemory() {
        val facts = listOf(Memory(content = "x".repeat(4000)), Memory(content = "small fact"))
        val profile = Settings(history = 0, context = 256, maxTokens = 40)
        val prompt = composePrompt(profile, "model", emptyList(), "hi", facts)
        assertEquals(2, prompt.messages.size)
        assertTrue(prompt.messages.first().content.contains("small fact"))
        assertFalse(prompt.messages.first().content.contains("xxxxx"))
        val privatePrompt = composePrompt(profile.copy(useMemory = false), "model", emptyList(), "hi", facts)
        assertFalse(privatePrompt.messages.first().content.contains("small fact"))
    }
}

