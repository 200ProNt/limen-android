package app.limen.chat.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.limen.chat.MainActivity
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xxhdpi")
class LimenUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun opensChatSettingsAndMemory() {
        compose.onNodeWithText("Подключить сервер").assertIsDisplayed()
        compose.onNodeWithContentDescription("История чатов").performClick()
        compose.onNodeWithText("Новый чат").assertIsDisplayed()
        compose.onNodeWithText("Новый чат").performClick()
        compose.onNodeWithText("Подключить сервер").performClick()
        compose.onNodeWithText("Настройки").assertIsDisplayed()
        compose.onNodeWithText("IP-адрес или имя").assertIsDisplayed()
        compose.onNodeWithText("Ассистент").performScrollTo().performClick()
        compose.onNodeWithText("Управление воспоминаниями").performScrollTo().performClick()
        compose.onNodeWithText("Добавить воспоминание").assertIsDisplayed()
    }

    @Test fun retriesAfterAuthFailureAndShowsBackupControls() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setBody("""{"data":[]}"""))
            compose.onNodeWithText("Подключить сервер").performClick()
            compose.onNodeWithText("IP-адрес или имя").performTextInput(server.hostName)
            compose.onNodeWithText("Порт").performTextReplacement(server.port.toString())
            compose.onNodeWithText("Сохранить").performClick()
            compose.waitUntil(8000) { compose.onAllNodesWithText("Повторить").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Повторить").performScrollTo().performClick()
            compose.waitUntil(8000) { compose.onAllNodesWithText("Сервер доступен").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(2, server.requestCount)
            compose.onNodeWithText("Чаты и память").performScrollTo().performClick()
            compose.onNodeWithText("Экспорт").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Импорт").performScrollTo().performClick()
            compose.onNodeWithText("Выбрать файл").assertIsDisplayed()
            compose.onNodeWithText("Отмена").performClick()
        }
    }

    @Test fun connectsSendsAndRendersCopyableCode() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"data":[{"id":"local-model"}]}"""))
            server.enqueue(MockResponse().setBody("""{"models":[{"type":"llm","key":"local-model","capabilities":{"reasoning":{"allowed_options":["off","on"],"default":"on"}}}]}"""))
            val code = 96.toChar().toString().repeat(3)
            val chunk = """{"choices":[{"delta":{"content":"${'$'}x${'$'}\n\n${code}kotlin\nval x = 1\n$code"}}]}"""
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: $chunk\n\ndata: [DONE]\n\n"))

            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]\n\n"))
            compose.onNodeWithText("Подключить сервер").performClick()
            compose.onNodeWithText("IP-адрес или имя").performTextInput(server.hostName)
            compose.onNodeWithText("Порт").performTextReplacement(server.port.toString())
            compose.onNodeWithText("Сохранить").performClick()
            compose.waitUntil(12_000) {
                compose.onAllNodesWithText("Сервер доступен").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.onNodeWithContentDescription("Рассуждения").performClick()
            compose.onNodeWithText("Выкл").performClick()
            compose.onNodeWithText("Напиши сообщение").performTextInput("Покажи Kotlin")
            compose.onNodeWithContentDescription("Отправить").performClick()
            compose.waitUntil(12_000) {
                compose.onAllNodesWithText("Копировать код").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Копировать код").assertIsDisplayed()
            compose.waitUntil(6000) { server.requestCount == 4 }
            assertEquals("/v1/models", server.takeRequest().path)
            assertEquals("/api/v1/models", server.takeRequest().path)
            val sent = server.takeRequest().body.readUtf8()
            org.junit.Assert.assertTrue(sent.contains("\"reasoning_effort\":\"none\""))
        }
    }
}
