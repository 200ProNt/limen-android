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

