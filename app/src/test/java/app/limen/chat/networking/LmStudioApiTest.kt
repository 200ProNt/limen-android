package app.limen.chat.networking

import app.limen.chat.memory.extractFact
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.buffer
import okio.source
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.TimeUnit

class LmStudioApiTest {
    private val server = MockWebServer()
    private val api = LmStudioApi()
    private lateinit var endpoint: Endpoint
    private val prompt = CompletionRequest("demo-local", listOf(PromptMessage("user", "Привет")), .6, .9, 40)

    @Before fun start() {
        server.start()
        endpoint = Endpoint(server.hostName, server.port, false)
    }

    @After fun stop() { server.shutdown() }

    @Test fun probeReportsRealStagesAndTimeout() = runBlocking {
        val stages = java.util.concurrent.CopyOnWriteArrayList<ProbeStage>()
        server.enqueue(MockResponse().setHeadersDelay(9, TimeUnit.SECONDS).setBody("""{"data":[]}"""))
        val error = runCatching { api.models(endpoint, "") { stages.add(it) } }.exceptionOrNull()
        assertTrue(error is SocketTimeoutException)
        assertTrue(ProbeStage.CONNECT in stages)
        assertEquals(ProbeStage.WAIT, stages.last())
        assertEquals(1, server.requestCount)
        val tail = Endpoint("100.83.1.1", 1235, false)
        assertTrue(tail.probeError(ProbeStage.CONNECT, SocketTimeoutException()).contains("Tailscale"))
        assertFalse(tail.probeError(ProbeStage.WAIT, SocketTimeoutException()).contains("Tailscale"))
    }

    @Test fun reasoningUsesOnlyAdvertisedOptionsAndRecognizesLoadedAliases() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"models":[
            {"type":"llm","key":"a","loaded_instances":[{"id":"alias"}],
             "capabilities":{"reasoning":{"allowed_options":["low","medium","high","other"],"default":"medium"}}},
            {"type":"llm","key":"b","capabilities":{}},
            {"type":"embedding","key":"c"}
        ]}"""))
        val modes = api.reasoningModes(endpoint, "secret")
        assertEquals("Bearer secret", server.takeRequest().getHeader("Authorization"))
        assertEquals(setOf("a", "alias"), modes.keys)
        val levels = modes.getValue("alias")
        assertEquals(listOf("low", "medium", "high"), levels.options)
        assertEquals("high", levels.effort("high"))
        assertNull(levels.effort("on"))
        assertNull(levels.effort(null))
        val toggle = ReasoningModes(listOf("off", "on"), "on")
        assertEquals("medium", toggle.effort("on"))
        assertEquals("none", toggle.effort("off"))
    }

    @Test fun memoryOnlyAcceptsDirectQuotesAndSkipsSecrets() = runBlocking {
        val text = "Мне нравятся тёмные темы"
        fun fact(value: Int) {
            val data = com.google.gson.Gson().toJson(mapOf("choices" to listOf(mapOf("delta" to
                mapOf("content" to """{"index":$value}""")))))
            server.enqueue(MockResponse().setHeader("Content-Type","text/event-stream").setBody("data: $data\n\ndata: [DONE]\n\n"))
        }
        fact(1)
        assertEquals(text, api.extractFact(endpoint, "", "m", text, "none"))
        fact(99)
        assertNull(api.extractFact(endpoint, "", "m", text, null))
        assertNull(api.extractFact(endpoint, "", "m", "Мой пароль для сайта — тест", null))
        assertEquals(2, server.requestCount)
    }

    @Test fun listModelsUsesAuthAndDeduplicatesIds() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"model-a"},{"id":"model-a"},{"id":"model-b"}]}"""))
        assertEquals(listOf("model-a", "model-b"), api.models(endpoint, "secret"))
        val request = server.takeRequest()
        assertEquals("/v1/models", request.path)
        assertEquals("GET", request.method)
        assertEquals("Bearer secret", request.getHeader("Authorization"))
    }

    @Test fun safeProbeRetriesTransientErrorOnce() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"ready"}]}"""))
        assertEquals(listOf("ready"), api.models(endpoint, ""))
        assertEquals(2, server.requestCount)
    }

    @Test fun unauthorizedRequestIsNotRetried() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        val error = runCatching { api.models(endpoint, "bad") }.exceptionOrNull() as ApiException
        assertEquals(401, error.status)
        assertTrue(error.message!!.contains("API-ключ"))
        assertEquals(1, server.requestCount)
    }

    @Test fun streamParsesFragmentedUtf8ReasoningMultipleDataLinesAndUsage() = runBlocking {
        val body = """
            : ping
            data: {"choices":[{"delta":{"reasoning":"думаю"}}]}

            data: {"choices":[
            data: {"delta":{"content":"Привет"}}]}

            data: {"choices":[{"delta":{"reasoning_content":" ещё","content":"!"}}]}

            data: {"choices":[],"usage":{"prompt_tokens":14,"completion_tokens":9,"total_tokens":23}}

            data: [DONE]
        """.trimIndent()
        server.enqueue(sse(body).setChunkedBody(body.replace("\n", "\r\n"), 3))
        val chunks = api.stream(endpoint, "secret", prompt).toList()
        assertEquals("Привет!", chunks.joinToString("") { it.content })
        assertEquals("думаю ещё", chunks.joinToString("") { it.reasoning })
        assertEquals(Usage(14, 9, 23), chunks.last().usage)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.path)
        assertEquals("text/event-stream", request.getHeader("Accept"))
        val requestBody = request.body.readUtf8()
        assertTrue(requestBody.contains("include_usage"))
        assertTrue(requestBody.contains("Привет"))
    }

    @Test fun endsWithoutInventingUsageWhenOnlyFinishReasonWasSent() = runBlocking {
        server.enqueue(sse("data: {\"choices\":[{\"delta\":{\"content\":\"part\"},\"finish_reason\":\"stop\"}]}"))
        val chunks = api.stream(endpoint, "", prompt).toList()
        assertEquals(listOf(Delta(content = "part")), chunks)
    }

    @Test fun truncatedStreamKeepsEmittedTextAndReportsFailure() = runBlocking {
        server.enqueue(sse("data: {\"choices\":[{\"delta\":{\"content\":\"part\"}}]}\n\n"))
        val received = mutableListOf<Delta>()
        val error = runCatching { api.stream(endpoint, "", prompt).toList(received) }.exceptionOrNull()
        assertTrue(error is ApiException)
        assertEquals(listOf(Delta(content = "part")), received)
        assertEquals(1, server.requestCount)
    }

    @Test fun transientPostFailureWithRetryAfterDoesNotReplay() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
        server.enqueue(sse("data: [DONE]\n\n"))
        val error = runCatching { api.stream(endpoint, "", prompt).toList() }.exceptionOrNull() as ApiException
        assertEquals(503, error.status)
        assertEquals(1, server.requestCount)
    }

    @Test fun postRedirectDoesNotLeakAuthorizationOrReplay() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/different")))
        server.enqueue(sse("data: [DONE]\n\n"))
        val error = runCatching { api.stream(endpoint, "secret", prompt).toList() }.exceptionOrNull() as ApiException
        assertEquals(307, error.status)
        assertEquals(1, server.requestCount)
    }

    @Test fun cancellationClosesStreamAndDoesNotReplay() = runBlocking {
        val event = "data: {\"choices\":[{\"delta\":{\"content\":\"x\"}}]}\n\n"
        ServerSocket(0).use { socket ->
            socket.soTimeout = 5_000
            val closed = async(Dispatchers.IO) {
                socket.accept().use { connection ->
                    connection.soTimeout = 5_000
                    val input = connection.source().buffer()
                    val headers = generateSequence { input.readUtf8Line() }.takeWhile { it.isNotEmpty() }.toList()
                    val length = headers.first { it.startsWith("Content-Length:", true) }.substringAfter(':').trim().toLong()
                    input.skip(length)
                    val output = connection.getOutputStream()
                    output.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: 8192\r\n\r\n" + event).toByteArray())
                    output.flush()
                    try {
                        assertTrue(input.exhausted())
                    } catch (_: SocketException) {
                        // The OS may report a TCP reset instead of EOF for an aborted response.
                    }
                }
            }
            val first = CompletableDeferred<Delta>()
            val job = launch {
                api.stream(Endpoint("127.0.0.1", socket.localPort, false), "", prompt).collect { first.complete(it) }
            }
            assertEquals("x", withTimeout(5_000) { first.await() }.content)
            withTimeout(5_000) { job.cancelAndJoin(); closed.await() }
        }
    }

    @Test fun readTimeoutIsReportedWithoutReplay() = runBlocking {
        val fastTimeout = LmStudioApi(OkHttpClient.Builder().readTimeout(200, TimeUnit.MILLISECONDS).build())
        server.enqueue(sse("data: [DONE]\n\n").setBodyDelay(700, TimeUnit.MILLISECONDS))
        val error = runCatching { fastTimeout.stream(endpoint, "", prompt).toList() }.exceptionOrNull()
        assertTrue(error is SocketTimeoutException)
        assertTrue(error!!.userMessage().contains("вовремя"))
        assertEquals(1, server.requestCount)
    }

    @Test fun rejectsPathAndSupportsLanAndIpv6Addresses() {
        assertEquals("http://100.64.10.2:1234/v1/models", Endpoint("100.64.10.2", 1234, false).url("models").toString())
        assertEquals("https://[fd7a:115c:a1e0::12]:444/v1/models", Endpoint("fd7a:115c:a1e0::12", 444, true).url("models").toString())
        assertThrows(IllegalArgumentException::class.java) { Endpoint("pc.local/path", 1234, false).url("models") }
    }

    private fun sse(body: String) = MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body)
}
