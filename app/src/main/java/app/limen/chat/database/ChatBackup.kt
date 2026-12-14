package app.limen.chat.database

import androidx.room.withTransaction
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import java.io.InputStream
import java.io.OutputStream
import java.io.InputStreamReader

private const val FORMAT = "limen-3"

// Leave room for the search copy and metadata in Android's SQLite cursor window.
private fun Message.checkSize() {
    val bytes = listOf(content, searchContent, reasoning, model, issue).sumOf { it.toByteArray().size.toLong() }
    require(bytes <= 1_900_000) { "Сообщение слишком большое для переноса." }
}

internal suspend fun ChatDatabase.exportBackup(output: OutputStream) = withTransaction {
    val writer = JsonWriter(output.bufferedWriter())
    with(writer) {
        beginObject().name("format").value(FORMAT).name("projects").beginArray()
        for (project in chats().allProjects()) {
            beginObject().name("id").value(project.id).name("name").value(project.name)
            name("instructions").value(project.instructions).name("shareHistory").value(project.shareHistory).endObject()
        }
        endArray().name("chats").beginArray()
        for (chat in chats().list()) {
            require(chat.model.length <= 400_000)
            beginObject().name("title").value(chat.title).name("model").value(chat.model)
            name("updatedAt").value(chat.updatedAt).name("pinned").value(chat.pinned).name("projectId").value(chat.projectId).name("messages").beginArray()
            for (m in chats().transcript(chat.id)) {
                m.checkSize()
                beginObject().name("role").value(m.role).name("content").value(m.content)
                name("reasoning").value(m.reasoning).name("model").value(m.model)
                name("status").value(if (m.status == "streaming") "stopped" else m.status)
                name("issue").value(m.issue).name("elapsedMs").value(m.elapsedMs)
                name("promptTokens").value(m.promptTokens).name("completionTokens").value(m.completionTokens)
                name("totalTokens").value(m.totalTokens).endObject()
            }
            endArray().endObject()
        }
        endArray().name("memories").beginArray()
        for (fact in memories().list().asReversed()) {
            beginObject().name("content").value(fact.content).name("updatedAt").value(fact.updatedAt).name("projectId").value(fact.projectId).endObject()
        }
        endArray().endObject()
        flush()
    }
}

// Read the versioned fields in wire order and reject missing, duplicate or extra fields.
private fun JsonReader.field(key: String) = require(nextName() == key)

private fun JsonReader.text(key: String, limit: Int = 1_900_000): String {
    field(key)
    require(peek() == JsonToken.STRING)
    return nextString().also { require(it.length <= limit) }
}

private fun JsonReader.number(key: String): Long? {
    field(key)
    if (peek() == JsonToken.NULL) {
        nextNull()
        return null
    }
    require(peek() == JsonToken.NUMBER)
    return nextString().toLong().also { require(it >= 0) }
}

private fun JsonReader.tokens(key: String) = number(key)?.also { require(it <= Int.MAX_VALUE) }?.toInt()

internal suspend fun ChatDatabase.importBackup(input: InputStream): String = withTransaction {
    val reader = JsonReader(InputStreamReader(input, Charsets.UTF_8.newDecoder()))
    reader.strictness = Strictness.STRICT
    var count = 0
    var facts = 0
    with(reader) {
        beginObject()
        val format = text("format")
        require(format in listOf(FORMAT, "limen-2", "limen-1"))
        val ids = mutableMapOf<Long, Long>()
        if (format == FORMAT) {
            field("projects")
            beginArray()
            while (hasNext()) {
                beginObject()
                val original = requireNotNull(number("id"))
                require(original > 0 && original !in ids)
                val name = text("name", 64)
                require(name.isNotBlank())
                val instructions = text("instructions", 12000)
                field("shareHistory")
                val share = nextBoolean()
                endObject()
                ids[original] = chats().insertProject(Project(name = name, instructions = instructions, shareHistory = share))
            }
            endArray()
        }
        fun projectId() = if (format == FORMAT) number("projectId")?.let { ids.getValue(it) } else null
        field("chats")
        beginArray()
        while (hasNext()) {
            beginObject()
            val title = text("title", 100)
            require(title.isNotBlank())
            val model = text("model", 400_000)
            val updatedAt = requireNotNull(number("updatedAt"))
            val pinned = if (format != "limen-1") {
                field("pinned")
                nextBoolean()
            } else false
            val id = chats().insertChat(Chat(title = title, model = model, updatedAt = updatedAt, pinned = pinned, projectId = projectId()))
            field("messages")
            beginArray()
            while (hasNext()) {
                beginObject()
                val message = Message(
                    chatId = id, role = text("role"), content = text("content"),
                    reasoning = text("reasoning"), model = text("model"), status = text("status"),
                    issue = text("issue"), elapsedMs = number("elapsedMs"), promptTokens = tokens("promptTokens"),
                    completionTokens = tokens("completionTokens"), totalTokens = tokens("totalTokens"),
                )
                message.checkSize()
                require(message.role == "user" || message.role == "assistant")
                require(message.status == "complete" || message.status == "stopped" || message.status == "error")
                endObject()
                chats().insertMessage(message)
            }
            endArray()
            endObject()
            count++
        }
        endArray()
        field("memories")
        beginArray()
        while (hasNext()) {
            beginObject()
            val content = text("content", 4000)
            require(content.isNotBlank())
            memories().insert(Memory(content = content, updatedAt = requireNotNull(number("updatedAt")), projectId = projectId()))
            endObject()
            facts++
        }
        endArray()
        endObject()
        require(peek() == JsonToken.END_DOCUMENT)
    }
    "Добавлено чатов: $count, воспоминаний: $facts"
}
