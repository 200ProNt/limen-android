package app.limen.chat.networking

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.EventListener
import okhttp3.Call
import java.net.InetSocketAddress
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.BufferedSource
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Endpoint(val host: String, val port: Int, val https: Boolean) {
    fun url(vararg path: String): HttpUrl {
        require(host.isNotBlank()) { "Укажи адрес компьютера в настройках." }
        require(host.none { it.isWhitespace() || it in "/?#@\\%" }) { "Введи только IP-адрес или имя компьютера." }
        require(port in 1..65535) { "Порт должен быть от 1 до 65535." }
        val builder = try {
            HttpUrl.Builder().scheme(if (https) "https" else "http").host(host).port(port)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Адрес компьютера введён неверно.")
        }
        builder.addPathSegment("v1")
        path.forEach { builder.addPathSegment(it) }
        return builder.build()
    }
}

data class PromptMessage(val role: String, val content: String)
data class CompletionRequest(
    val model: String,
    val messages: List<PromptMessage>,
    val temperature: Double,
    val top_p: Double,
    val max_tokens: Int,
    val stream: Boolean = true,
    val reasoning_effort: String? = null,
    val stream_options: Map<String, Boolean> = mapOf("include_usage" to true),
)

data class Usage(val prompt: Int?, val completion: Int?, val total: Int?)
data class Delta(val content: String = "", val reasoning: String = "", val usage: Usage? = null)

class ApiException(val status: Int?, message: String) : IOException(message)

enum class ProbeStage(val label: String) {
    START("Начинаю проверку"), DNS("Ищу адрес"), CONNECT("Подключаюсь к порту"),
    TLS("Проверяю HTTPS"), WAIT("Жду ответ API"), READ("Читаю список моделей"), RETRY("Повторяю запрос")
}

private class ProbeListener(val report: (ProbeStage) -> Unit) : EventListener() {
    override fun dnsStart(call: Call, domainName: String) = report(ProbeStage.DNS)
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) = report(ProbeStage.CONNECT)
    override fun secureConnectStart(call: Call) = report(ProbeStage.TLS)
    override fun requestHeadersEnd(call: Call, request: Request) = report(ProbeStage.WAIT)
    override fun responseHeadersEnd(call: Call, response: Response) = report(ProbeStage.READ)
}

fun Endpoint.probeError(stage: ProbeStage, error: Exception): String {
    if (error is ApiException || error !is IOException) return error.userMessage()
    val hint = when (stage) {
        ProbeStage.DNS -> "Не удалось найти компьютер. Проверь имя или введи IP."
        ProbeStage.TLS -> "Не удалось установить HTTPS. Проверь протокол и сертификат."
        ProbeStage.WAIT, ProbeStage.READ -> "LM Studio не завершил ответ. Проверь API и загрузку компьютера."
        else -> {
            val tail = Regex("""100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.\d+\.\d+""").matches(host) || host.endsWith(".ts.net", true)
            "Нет связи с $host:$port. " + if (tail) "Проверь Tailscale на телефоне и ПК, затем сервер LM Studio."
            else "Проверь сеть, порт и запуск сервера LM Studio."
        }
    }
    return if (error is SocketTimeoutException) "Время ожидания истекло. $hint" else hint
}

data class ReasoningModes(val options: List<String>, val default: String) {
    fun effort(choice: String?): String? = when (choice?.takeIf { it in options }) {
        "off" -> "none"
        "on" -> "medium"
        "low", "medium", "high" -> choice
        else -> null
    }
}

class LmStudioApi(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    private val probe = http.newBuilder().eventListenerFactory {
        it.request().tag(ProbeListener::class.java) ?: EventListener.NONE
    }.build()
    private val gson = Gson()

    suspend fun models(endpoint: Endpoint, key: String, report: (ProbeStage) -> Unit = {}): List<String> =
        withTimeoutOrNull(6500) {
            val request = request(endpoint.url("models"), key).tag(ProbeListener::class.java, ProbeListener(report)).get().build()
            probeModels(request, report)
        } ?: throw SocketTimeoutException()

    private suspend fun probeModels(request: Request, report: (ProbeStage) -> Unit): List<String> {
        return try {
            loadModels(request)
        } catch (error: IOException) {
            if (error is ApiException && error.status !in listOf(502, 503, 504)) throw error
            if (error is SSLException || error is UnknownHostException || error is ConnectException || error is NoRouteToHostException) throw error
            report(ProbeStage.RETRY)
            delay(550)
            loadModels(request)
        }
    }

    suspend fun reasoningModes(endpoint: Endpoint, key: String): Map<String, ReasoningModes> {
        val url = endpoint.url("models").newBuilder().encodedPath("/api/v1/models").build()
        val root = withTimeoutOrNull(3500) { getJson(request(url, key).build()) } ?: return emptyMap()
        val entries = root.get("models") as? com.google.gson.JsonArray ?: return emptyMap()
        return buildMap {
            for (entry in entries) {
                val model = entry as? JsonObject ?: continue
                if (model.get("type").string() != "llm") continue
                val caps = model.get("capabilities") as? JsonObject ?: continue
                val config = caps.get("reasoning") as? JsonObject ?: continue
                val allowed = config.get("allowed_options") as? com.google.gson.JsonArray ?: continue
                val options = allowed.mapNotNull { it.string() }.distinct()
                    .filter { it in listOf("off", "on", "low", "medium", "high") }
                val default = config.get("default").string()?.takeIf { it in options } ?: continue
                val modes = ReasoningModes(options, default)
                model.get("key").string()?.let { put(it, modes) }
                (model.get("loaded_instances") as? com.google.gson.JsonArray)?.forEach { instance ->
                    (instance as? JsonObject)?.get("id").string()?.let { put(it, modes) }
                }
            }
        }
    }

    private suspend fun loadModels(request: Request): List<String> {
        val data = getJson(request).get("data") as? com.google.gson.JsonArray
            ?: throw ApiException(null, "Сервер вернул неожиданный список моделей.")
        return data.mapNotNull { (it as? JsonObject)?.get("id").string() }
            .filter { it.isNotBlank() }.distinct()
    }

    private suspend fun getJson(request: Request): JsonObject = suspendCancellableCoroutine { continuation ->
        val call = probe.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                try {
                    val models = response.use {
                        checkResponse(it)
                        parse(it.body?.string().orEmpty())
                    }
                    continuation.resume(models)
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            }
        })
    }

    fun stream(endpoint: Endpoint, key: String, completion: CompletionRequest) = callbackFlow {
        val jsonBody = gson.toJson(completion).toRequestBody("application/json".toMediaType())
        val request = request(endpoint.url("chat", "completions"), key)
            .header("Accept", "text/event-stream")
            .post(object : RequestBody() {
                override fun contentType(): MediaType? = jsonBody.contentType()
                override fun contentLength(): Long = jsonBody.contentLength()
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) = jsonBody.writeTo(sink)
            }).build()
        val call = http.newCall(request)
        val reader = launch(Dispatchers.IO) {
            try {
                call.execute().use { response ->
                    checkResponse(response)
                    val body = response.body ?: throw ApiException(null, "Сервер вернул пустой ответ.")
                    if (body.contentType()?.let { it.type == "text" && it.subtype == "event-stream" } != true) {
                        throw ApiException(null, "Сервер не открыл поток SSE. Проверь адрес и версию LM Studio.")
                    }
                    readStream(body.source()) { send(it) }
                }
                close()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                close(error)
            }
        }
        awaitClose {
            call.cancel()
            reader.cancel()
        }
    }.buffer(64)

    private fun request(url: HttpUrl, key: String): Request.Builder = Request.Builder().url(url).apply {
        if (key.isNotBlank()) header("Authorization", "Bearer $key")
    }

    private fun checkResponse(response: Response) {
        if (response.isSuccessful) return
        val message = when (response.code) {
            401, 403 -> "Сервер отклонил API-ключ. Проверь настройки LM Studio."
            404 -> "Сервер не нашёл endpoint или модель."
            429 -> "Сервер занят. Повтори запрос позже."
            502, 503, 504 -> "Сервер временно недоступен."
            else -> "Сервер вернул HTTP ${response.code}."
        }
        val detail = if (response.code == 400 || response.code == 500) {
            runCatching { apiError(parse(response.peekBody(8192).string())) }.getOrNull()?.take(500)
        } else null
        throw ApiException(response.code, listOfNotNull(message, detail).joinToString(" "))
    }
}

internal suspend fun readStream(source: BufferedSource, emit: suspend (Delta) -> Unit) {
    var finished = false
    val event = StringBuilder()
    while (true) {
        val line = source.readUtf8Line()
        if (line == null || line.isEmpty()) {
            if (event.isNotEmpty()) {
                val data = event.toString().trim()
                event.clear()
                if (data == "[DONE]") return
                val chunk = parse(data)
                apiError(chunk)?.let { throw ApiException(null, it.take(500)) }
                val choice = (chunk.get("choices") as? com.google.gson.JsonArray)?.firstOrNull() as? JsonObject
                val finish = choice?.get("finish_reason").string()
                if (finish != null) finished = true
                val delta = choice?.get("delta") as? JsonObject
                val usage = chunk.get("usage") as? JsonObject
                val parsed = Delta(
                    content = delta?.get("content").string().orEmpty(),
                    reasoning = (delta?.get("reasoning_content").string() ?: delta?.get("reasoning").string()).orEmpty(),
                    usage = usage?.let { Usage(it.count("prompt_tokens"), it.count("completion_tokens"), it.count("total_tokens")) },
                )
                if (parsed.content.isNotEmpty() || parsed.reasoning.isNotEmpty() || parsed.usage != null) emit(parsed)
            }
            if (line == null) break
        } else if (line == "data" || line.startsWith("data:")) {
            if (event.isNotEmpty()) event.append('\n')
            event.append(line.substringAfter(':', "").removePrefix(" "))
        }
    }
    if (!finished) throw ApiException(null, "Поток оборвался. Полученный текст сохранён.")
}

private fun JsonElement?.string(): String? =
    takeIf { it?.isJsonPrimitive == true && it.asJsonPrimitive.isString }?.asString

private fun JsonObject.count(field: String): Int? =
    runCatching { get(field)?.asString?.toIntOrNull()?.takeIf { it >= 0 } }.getOrNull()

private fun parse(raw: String): JsonObject = try {
    JsonParser.parseString(raw) as? JsonObject ?: throw JsonParseException("Expected object")
} catch (_: JsonParseException) {
    throw ApiException(null, "Сервер прислал данные в неожиданном формате.")
}

private fun apiError(json: JsonObject): String? =
    (json.get("error") as? JsonObject)?.get("message").string() ?: json.get("error").string()

fun Throwable.userMessage(): String = when (this) {
    is ApiException, is IllegalArgumentException, is IllegalStateException -> message ?: "Не удалось выполнить действие."
    is SocketTimeoutException -> "Сервер не ответил вовремя. Проверь подключение или загрузку модели."
    is UnknownHostException -> "Адрес компьютера не найден."
    is NoRouteToHostException, is ConnectException -> "Не удалось подключиться. Проверь LM Studio, адрес и сеть."
    is SSLException -> "Не удалось проверить HTTPS-сертификат сервера."
    is IOException -> "Подключение прервалось. Проверь сеть и повтори запрос при необходимости."
    else -> "Не удалось выполнить действие."
}
