package app.limen.chat

import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import app.limen.chat.database.ChatDatabase
import app.limen.chat.inference.Inference
import app.limen.chat.memory.MemoryRepository
import app.limen.chat.networking.LmStudioApi
import app.limen.chat.settings.SettingsStore
import app.limen.chat.ui.LimenScreen

class LimenApp : Application() {
    val database by lazy { ChatDatabase.open(this) }
    val settings by lazy { SettingsStore(this) }
    val memory by lazy { MemoryRepository(database.memories()) }
    val api by lazy { LmStudioApi() }
    val inference by lazy { Inference(database, memory, api, SystemClock::elapsedRealtime) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { LimenScreen(viewModel()) }
    }
}

