package app.limen.chat.database

import android.app.Application
import android.content.Context
import androidx.room.Room
import app.limen.chat.inference.Inference
import app.limen.chat.inference.Turn
import app.limen.chat.memory.MemoryRepository
import app.limen.chat.networking.ApiException
import app.limen.chat.networking.LmStudioApi
import app.limen.chat.settings.Settings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChatDatabaseTest {
    private lateinit var context: Context
    private lateinit var db: ChatDatabase
    private lateinit var file: String

    @Before fun open() {
        context = RuntimeEnvironment.getApplication()
        file = "test-${UUID.randomUUID()}.db"
        db = Room.databaseBuilder(context, ChatDatabase::class.java, file).build()
    }

    @After fun clean() {
        db.close()
        context.deleteDatabase(file)
    }

    @Test fun migratesV1AndPinsWithoutChangingDates() = runBlocking {
        db.close()
        val schema = com.google.gson.JsonParser.parseString(
            java.io.File("schemas/app.limen.chat.database.ChatDatabase/1.json").readText()
        ).asJsonObject.getAsJsonObject("database")
        context.openOrCreateDatabase(file, 0, null).use { sql ->
            for (entry in schema.getAsJsonArray("entities")) {
                val entity = entry.asJsonObject
                fun create(json: com.google.gson.JsonObject) = sql.execSQL(
                    json["createSql"].asString.replace("\${TABLE_NAME}", entity["tableName"].asString)
                )
                create(entity)
                entity.getAsJsonArray("indices")?.forEach { create(it.asJsonObject) }
            }
            sql.execSQL("INSERT INTO chats VALUES(1,'Чат А','m',10,'чат а')")
            sql.execSQL("INSERT INTO messages(id,chatId,role,content,reasoning,model,status,issue,searchContent) VALUES(1,1,'user','Текст','','','complete','','текст')")
            sql.execSQL("INSERT INTO memories VALUES(1,'Факт',10)")
            sql.version = 1
        }
        db = Room.databaseBuilder(context, ChatDatabase::class.java, file).build()
        val dao = db.chats()
        assertFalse(dao.chat(1)!!.pinned)
        assertEquals("Текст", dao.transcript(1).single().content)
        assertEquals("Факт", db.memories().list().single().content)
        val newer = dao.insertChat(Chat(title = "Чат Б", updatedAt = 20))
        dao.pin(1, true)
        assertEquals(1L, dao.chats().first().first().id)
        assertEquals(1L, dao.search("чат").first().first().id)
        assertEquals(10L, dao.chat(1)!!.updatedAt)
        dao.pin(1, false)
        assertEquals(newer, dao.chats().first().first().id)
    }

    @Test fun projectsIsolateFactsAndRetrieveEarlierConversations() = runBlocking {
        val dao = db.chats()
        val project = dao.insertProject(Project(name = "Сад", instructions = "Учитывай климат"))
        val other = dao.insertProject(Project(name = "Код"))
        val first = dao.insertChat(Chat(projectId = project))
        val privateChat = dao.insertChat(Chat(projectId = other))
        val msg = Message(chatId = first, role = "user", content = "Посадили сливу")
        dao.insertMessage(msg)
        dao.insertMessage(msg.copy(chatId = privateChat, content = "Чужой чат"))
        db.memories().insert(Memory(content = "Общий факт"))
        assertTrue(db.memories().rememberOnce("Северный склон", 10, project, first) > 0)
        assertEquals(-1L, db.memories().rememberOnce("Северный склон", 11, project, first))
        assertTrue(db.memories().scoped(other).isEmpty())
        assertEquals(1, db.memories().scoped(null).size)
        MockWebServer().use { server ->
            server.start()
            val profile = Settings(host = server.hostName, port = server.port)
            val inference = Inference(db, MemoryRepository(db.memories()), LmStudioApi()) { 1L }
            server.enqueue(answer("Сливу"))
            inference.run(null, profile, "", "model", Turn.Send("Что посадили?"), projectId = project) {}
            val payload = server.takeRequest().body.readUtf8()
            for (term in listOf("Учитывай климат", "Северный склон", "Посадили сливу")) assertTrue(payload.contains(term))
            for (term in listOf("Чужой чат", "Общий факт")) assertFalse(payload.contains(term))
            dao.updateProject(dao.project(project)!!.copy(shareHistory = false))
            server.enqueue(answer("Нет сведений"))
            inference.run(null, profile, "", "model", Turn.Send("Что посадили?"), projectId = project) {}
            assertFalse(server.takeRequest().body.readUtf8().contains("Посадили сливу"))
        }
        val output = java.io.ByteArrayOutputStream()
        db.exportBackup(output)
        db.importBackup(output.toByteArray().inputStream())
        val copy = dao.allProjects().last { it.name == "Сад" }
        assertNotEquals(project, copy.id)
        assertEquals(3, dao.list().count { it.projectId == copy.id })
        assertEquals("Северный склон", db.memories().scoped(copy.id).single().content)
        dao.deleteProject(project)
        assertNull(dao.chat(first)!!.projectId)
        assertTrue(db.memories().scoped(project).isEmpty())
    }

    @Test fun backupRemapsIdsAndRollsBackInvalidFiles() = runBlocking {
        val dao = db.chats()
        val id = dao.insertChat(Chat(title = "Кот", model = "qwen", pinned = true))
        dao.insertMessage(Message(chatId = id, role = "user", content = "Привет"))
        dao.insertMessage(Message(chatId = id, role = "assistant", content = "Да", reasoning = "мысль", completionTokens = 2))
        db.memories().insert(Memory(content = "Факт"))
        val output = java.io.ByteArrayOutputStream()
        db.exportBackup(output)
        val json = output.toString("UTF-8")
        assertFalse(json.contains("searchContent"))
        for (invalid in listOf(json.dropLast(1), json + "x", json.replace("assistant", "system"), json.replace("limen-3", "limen-9"))) {
            assertTrue(runCatching { db.importBackup(invalid.byteInputStream()) }.isFailure)
            assertEquals(1, dao.list().size)
            assertEquals(1, db.memories().list().size)
        }
        db.importBackup(json.byteInputStream())
        val copy = dao.list().last()
        assertNotEquals(id, copy.id)
        assertEquals(dao.chat(id), copy.copy(id = id))
        assertEquals(2, dao.search("привет").first().size)
        assertEquals(dao.transcript(id).map { it.copy(id = 0, chatId = copy.id) }, dao.transcript(copy.id).map { it.copy(id = 0) })
        assertEquals(listOf("Факт", "Факт"), db.memories().list().map { it.content })
        val v2 = json.replace("limen-3", "limen-2").replace("\"projects\":[],", "").replace(",\"projectId\":null", "")
        db.importBackup(v2.byteInputStream())
        assertTrue(dao.list().last().pinned)
        db.importBackup(v2.replace("limen-2", "limen-1").replace(",\"pinned\":true", "").byteInputStream())
        assertFalse(dao.list().last().pinned)
    }

    @Test fun persistsSearchesRestoresStreamsAndCascadesDeletes() = runBlocking {
        val dao = db.chats()
        val id = dao.insertChat(Chat(title = "Рыжий кот"))
        dao.insertMessage(Message(chatId = id, role = "user", content = "ПРИВЕТ Мир"))
        dao.insertMessage(Message(chatId = id, role = "assistant", content = "часть", status = "streaming"))
        val memories = MemoryRepository(db.memories())
        memories.save(null, "Живу за городом")
        val fact = memories.forPrompt().single()
        memories.save(fact.id, "Люблю книги")

        assertEquals(id, dao.search("привет").first().single().id)
        assertEquals(id, dao.search("рыжий").first().single().id)
        assertTrue(dao.search("%").first().isEmpty())
        dao.rename(id, "Домашний чат")
        assertEquals(id, dao.search("домашний").first().single().id)
        db.close()
        db = Room.databaseBuilder(context, ChatDatabase::class.java, file).build()
        db.chats().recoverInterrupted()
        assertEquals("Домашний чат", db.chats().chat(id)?.title)
        assertEquals("stopped", db.chats().transcript(id).last().status)
        assertEquals("часть", db.chats().transcript(id).last().content)
        assertEquals("Люблю книги", db.memories().list().single().content)
        db.chats().deleteChat(id)
        assertTrue(db.chats().transcript(id).isEmpty())
        assertEquals(1, db.memories().list().size)
        db.memories().delete(fact.id)
        assertTrue(db.memories().list().isEmpty())
    }

    @Test fun savesPartialResponseAndEditsAndRetriesAtomically() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val profile = Settings(host = server.hostName, port = server.port)
            val memory = MemoryRepository(db.memories())
            memory.save(null, "Пишу по-русски")
            val inference = Inference(db, memory, LmStudioApi()) { System.nanoTime() / 1_000_000 }
            var chat = 0L
            server.enqueue(sse("data: {\"choices\":[{\"delta\":{\"content\":\"Черновик\"}}]}\n\n"))
            val failure = runCatching {
                inference.run(null, profile, "", "model-a", Turn.Send("первый")) { chat = it }
            }.exceptionOrNull()
            assertTrue(failure is ApiException)
            val initial = db.chats().transcript(chat)
            assertEquals("Черновик", initial.last().content)
            assertEquals("error", initial.last().status)
            assertNull(initial.last().completionTokens)
            assertTrue(server.takeRequest().body.readUtf8().contains("Пишу по-русски"))

            server.enqueue(answer("Готово"))
            inference.run(chat, profile, "", "model-a", Turn.Retry(initial.last().id)) {}
            assertEquals(listOf("первый", "Готово"), db.chats().transcript(chat).map { it.content })

            server.enqueue(answer("Второй ответ"))
            inference.run(chat, profile, "", "model-b", Turn.Send("второй")) {}
            assertEquals("model-b", db.chats().chat(chat)?.model)

            val beforeInvalidEdit = db.chats().transcript(chat)
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    inference.run(
                        chat, profile.copy(context = 140, maxTokens = 130), "", "model-b",
                        Turn.Edit(initial.first().id, "не вмещается"),
                    ) {}
                }
            }
            assertEquals(beforeInvalidEdit, db.chats().transcript(chat))

            server.enqueue(answer("Новый ответ"))
            inference.run(chat, profile, "", "model-b", Turn.Edit(initial.first().id, "изменённый")) {}
            assertEquals(listOf("изменённый", "Новый ответ"), db.chats().transcript(chat).map { it.content })
            assertEquals(chat, db.chats().search("изменённый").first().single().id)
            assertEquals(4, server.requestCount)
        }
    }

    private fun sse(text: String) = MockResponse().setHeader("Content-Type", "text/event-stream").setBody(text)
    private fun answer(text: String) = sse("data: {\"choices\":[{\"delta\":{\"content\":\"$text\"}}]}\n\ndata: [DONE]\n\n")
}
