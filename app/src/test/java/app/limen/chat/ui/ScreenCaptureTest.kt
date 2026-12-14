package app.limen.chat.ui

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.core.view.drawToBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import app.limen.chat.LimenApp
import app.limen.chat.networking.ReasoningModes
import app.limen.chat.MainActivity
import app.limen.chat.database.Chat
import app.limen.chat.database.Message
import app.limen.chat.settings.Settings
import app.limen.chat.settings.AppFont
import app.limen.chat.settings.LauncherIcon
import app.limen.chat.settings.SettingsStore
import app.limen.chat.settings.Theme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenCaptureTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun launcherIcon() {
        val icon = ui.activity.getDrawable(ui.activity.applicationInfo.icon) as android.graphics.drawable.AdaptiveIconDrawable
        val mono = checkNotNull(icon.monochrome)
        val folder = System.getenv("LIMEN_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        val bitmap = Bitmap.createBitmap(760, 292, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(0xffebebf2.toInt())
        fun draw(x: Int, size: Int, radius: Float, themed: Boolean = false) {
            canvas.save()
            canvas.translate(x.toFloat(), (bitmap.height - size) / 2f)
            canvas.clipPath(android.graphics.Path().apply {
                addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), radius, radius, android.graphics.Path.Direction.CW)
            })
            icon.setBounds(0, 0, size, size)
            if (themed) {
                canvas.drawColor(0xffc7d7ea.toInt())
                mono.bounds = icon.foreground.bounds
                mono.setTint(0xff22304a.toInt())
                mono.draw(canvas)
            } else {
                icon.background.draw(canvas)
                icon.foreground.draw(canvas)
            }
            canvas.restore()
        }
        draw(26, 240, 120f)
        draw(310, 156, 42f)
        draw(510, 48, 24f)
        draw(602, 128, 64f, true)
        File(folder, "launcher.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun launcherSwitches() {
        val app = ui.activity.applicationContext
        val pm = app.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        fun verify(expected: LauncherIcon) {
            val activity = pm.queryIntentActivities(intent, 0).single().activityInfo
            check(activity.name == expected.component(app).className)
            check(activity.targetActivity == MainActivity::class.java.name)
            check(LauncherIcon.current(app) == expected)
            val icon = app.getDrawable(activity.icon) as android.graphics.drawable.AdaptiveIconDrawable
            checkNotNull(icon.monochrome)
        }
        verify(LauncherIcon.Harmony)
        for (icon in LauncherIcon.entries.drop(1) + LauncherIcon.Harmony) {
            icon.applyTo(app)
            verify(icon)
        }
    }

    @Test fun iconFollowsSavedAvatarOnlyWhileLinked() {
        val app = ui.activity.application as LimenApp
        val sync = "Синхронизировать с аватаром"
        fun back() = ui.onNodeWithContentDescription("Назад").performClick()
        fun save() {
            ui.onNodeWithText("Сохранить").performClick()
            ui.waitUntil(5000) { ui.onAllNodesWithText("Настройки сохранены").fetchSemanticsNodes().isNotEmpty() }
        }
        ui.onNodeWithText("Подключить сервер").performClick()
        ui.onNodeWithText("Ассистент").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Орбита").performClick()
        back()
        ui.onNodeWithText("Оформление").performScrollTo().performClick()
        ui.onNodeWithContentDescription(sync).assertIsOff().performClick()
        ui.onNodeWithContentDescription("Значок Лотос").assertDoesNotExist()
        check(LauncherIcon.current(app) == LauncherIcon.Harmony)
        save()
        check(LauncherIcon.current(app) == LauncherIcon.Orbit)
        check(SettingsStore(app).data.value.syncLauncherIcon)
        back()
        ui.onNodeWithText("Ассистент").performClick()
        ui.onNodeWithContentDescription("Лотос").performClick()
        check(LauncherIcon.current(app) == LauncherIcon.Orbit)
        save()
        check(LauncherIcon.current(app) == LauncherIcon.Lotus)
        back()
        ui.onNodeWithText("Оформление").performClick()
        ui.onNodeWithContentDescription(sync).assertIsOn().performClick()
        ui.onNodeWithContentDescription("Значок Лотос").assertIsSelected()
        save()
        back()
        ui.onNodeWithText("Ассистент").performClick()
        ui.onNodeWithContentDescription("Призма").performClick()
        save()
        check(LauncherIcon.current(app) == LauncherIcon.Lotus)
    }

    @Test fun screens() {
        val folder = System.getenv("LIMEN_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        fun shot(name: String) {
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(600)
            ui.waitForIdle()
            val bitmap = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
            File(folder, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        val app = ui.activity.application as LimenApp
        val vm = ui.runOnIdle { ViewModelProvider(ui.activity)[ChatViewModel::class.java] }
        val profile = Settings(host = "192.0.2.10", port = 1234, theme = Theme.DARK, dynamicColors = false)
        val model = "qwen4-35b-a3b@iq3_xxs"
        ui.mainClock.autoAdvance = false
        ui.runOnIdle {
            ui.activity.setContent { androidx.compose.runtime.key("motion") { LimenScreen(vm) } }
        }
        ui.mainClock.advanceTimeBy(800)
        val id = runBlocking {
            app.settings.save(profile, "", false)
            val dao = app.database.chats()
            listOf("Музыка для работы", "Ошибки в коде на Python", "Идеи для игры", "План поездки в Казань").forEach {
                dao.insertChat(Chat(title = it, model = model, updatedAt = System.currentTimeMillis() -
                    when (it) {
                        "План поездки в Казань" -> 0L
                        "Идеи для игры" -> 86_400_000L
                        else -> 259_200_000L
                    }))
            }
            val chat = dao.insertChat(Chat(title = "Съёмка на телефон", model = model))
            dao.insertMessage(Message(chatId = chat, role = "user", content = "Как красиво снять закат на телефон?"))
            dao.insertMessage(Message(chatId = chat, role = "assistant", content = "Попробуй снять **силуэт на фоне неба**. Найди один заметный объект — дерево, человека или крышу дома.\n\n**Перед съёмкой**\n\n1. Протри объектив и включи сетку.\n2. Коснись неба рядом с солнцем и немного снизь экспозицию.\n3. Поставь горизонт на нижнюю треть кадра.\n\nОстанься ещё на 10 минут после заката. В это время небо часто становится розовым.", model = model))
            chat
        }
        ui.runOnIdle { vm.connection.value = Connection(profile.endpoint(), listOf(model, "gpt-oss-20b", "qwen2.5-coder-7b-instruct", "qwen/qwen3.5-9b"), true, modes = mapOf(model to ReasoningModes(listOf("off", "on"), "on"))) }
        shot("home")
        ui.mainClock.advanceTimeBy(2100)
        shot("harmony")
        ui.mainClock.autoAdvance = true
        check(!File(folder, "home.png").readBytes().contentEquals(File(folder, "harmony.png").readBytes()))
        ui.onNodeWithContentDescription("Выбор модели").performClick()
        shot("models")
        ui.onNodeWithContentDescription("Рассуждения").performClick()
        shot("reasoning")
        ui.onNodeWithText("Выкл").performClick()
        ui.waitForIdle()
        ui.runOnIdle { vm.select(id) }
        ui.waitUntil(5000) { ui.onAllNodesWithText("Как красиво снять закат на телефон?").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle { }
        Thread.sleep(350)
        shot("chat")
        runBlocking { app.settings.save(profile.copy(theme = Theme.LIGHT), "", false) }
        shot("light")
        runBlocking { app.settings.save(profile, "", false) }
        ui.onNodeWithContentDescription("История чатов").performClick()
        ui.onAllNodesWithContentDescription("Действия с чатом")[2].performClick()
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(350)
        ui.runOnIdle {
            val popup = android.view.inspector.WindowInspector.getGlobalWindowViews().lastOrNull {
                it !== ui.activity.window.decorView && it.width > 0 && it.height > 0
            }
            if (popup != null) File(folder, "menu.png").outputStream().use {
                popup.drawToBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        ui.onNodeWithText("Закрепить").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Закреплённые").fetchSemanticsNodes().isNotEmpty() }
        shot("history")
        ui.onAllNodesWithContentDescription("Действия с чатом")[0].performClick()
        ui.onNodeWithText("Открепить").assertIsDisplayed()
        ui.onNodeWithText("Открепить").performClick()
        ui.onNodeWithContentDescription("Создать проект").performClick()
        ui.onNodeWithText("Название проекта").performTextInput("Фотография")
        ui.onNodeWithText("Инструкции проекта").performTextInput("Помогай с мобильной съёмкой. Объясняй настройки на примерах.")
        shot("editor")
        ui.onNodeWithText("Создать").performScrollTo().performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Фотография").fetchSemanticsNodes().isNotEmpty() }
        shot("project")
        ui.onNodeWithContentDescription("Выбор проекта").performClick()
        ui.onNodeWithText("Без проекта").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Съёмка на телефон").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Съёмка на телефон").performClick()
        ui.onAllNodesWithContentDescription("Настройки").onFirst().performClick()
        shot("settings")
        runBlocking { app.settings.save(profile.copy(theme = Theme.LIGHT), "", false) }
        shot("settings-light")
        runBlocking { app.settings.save(profile, "", false) }
        ui.onNodeWithText("Ассистент").performClick()
        shot("assistant")
        for ((i, title) in listOf("Орбита", "Волна", "Лотос", "Призма").withIndex()) {
            ui.onNodeWithContentDescription(title).performClick()
            shot("avatar$i")
        }
        ui.onNodeWithContentDescription("Орбита").performClick()
        ui.onNodeWithContentDescription("Назад").performClick()
        ui.onNodeWithText("Оформление").performClick()
        ui.onNodeWithContentDescription("Значок Лотос").performClick()
        shot("icons")
        val sync = ui.onNodeWithContentDescription("Синхронизировать с аватаром")
        sync.performClick()
        shot("sync")
        sync.performClick()
        ui.onNodeWithText("Хвоя").performScrollTo().performClick()
        ui.onNodeWithText("Serif").performScrollTo().performClick()
        ui.onNodeWithText("Режим").performScrollTo()
        shot("appearance")
        ui.onNodeWithText("Сохранить").performClick()
        ui.waitUntil(5000) { app.settings.data.value.font == AppFont.SERIF }
        shot("saved-icons")
        check(LauncherIcon.current(app) == LauncherIcon.Lotus)
        check(app.settings.data.value.avatar == LauncherIcon.Orbit.symbol)
        ui.onNodeWithContentDescription("Назад").performClick()
        shot("orbit-settings")
        ui.onNodeWithContentDescription("Назад").performClick()
        Thread.sleep(350)
        shot("serif")
        ui.onNodeWithContentDescription("История чатов").performClick()
        shot("orbit-history")
    }
}
