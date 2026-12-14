package app.limen.chat.networking

import app.limen.chat.memory.extractFact
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LiveLmStudioTest {
    @Test fun getsModelsAndStreamsAnAnswerFromLmStudio() = runBlocking {
        val model = System.getenv("LIMEN_TEST_MODEL").orEmpty()
        val port = System.getenv("LIMEN_TEST_PORT")?.toIntOrNull()
        assumeTrue("Set LIMEN_TEST_MODEL and LIMEN_TEST_PORT to use a running LM Studio", model.isNotEmpty() && port != null)
        val endpoint = Endpoint("127.0.0.1", checkNotNull(port), false)
        val key = System.getenv("LIMEN_TEST_API_KEY").orEmpty()
        val api = LmStudioApi()
        assertTrue(api.models(endpoint, key).contains(model))
        val response = api.stream(
            endpoint, key, CompletionRequest(
                model, listOf(PromptMessage("user", "Reply with one word: hello.")), 0.1, 0.9, 24,
            ),
        ).toList()
        assertTrue(response.any { it.content.isNotBlank() })
        val fact = "Я предпочитаю короткие ответы на русском языке"
        val effort = api.reasoningModes(endpoint, key)[model]?.effort("off")
        val extracted = api.extractFact(endpoint, key, model, fact, effort)
        assertTrue(extracted != null && extracted in fact)
    }
}
