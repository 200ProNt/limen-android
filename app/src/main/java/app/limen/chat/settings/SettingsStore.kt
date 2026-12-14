package app.limen.chat.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.limen.chat.networking.Endpoint
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class Theme(val label: String) {
    SYSTEM("Системная"), LIGHT("Светлая"), DARK("Тёмная"), AMOLED("AMOLED")
}

enum class Palette(val label: String) {
    IRIS("Ирис"), PINE("Хвоя"), ROSE("Роза"), SAND("Песок"), SEA("Море")
}

enum class AppFont(val label: String) {
    SYSTEM("Системный"), SERIF("Serif"), MONO("Mono")
}

enum class Voice(val label: String, val instruction: String) {
    NORMAL("Обычный", ""), BRIEF("Краткий", "Отвечай кратко и по существу."),
    WARM("Дружеский", "Общайся тепло и непринуждённо, на ты."),
    TEACH("Наставник", "Объясняй по шагам и приводи понятные примеры.")
}

data class Settings(
    val host: String = "",
    val port: Int = 1234,
    val https: Boolean = false,
    val name: String = "Limen",
    val avatar: String = "✦",
    val systemPrompt: String = "",
    val temperature: Double = 0.7,
    val topP: Double = 0.95,
    val maxTokens: Int = 1024,
    val context: Int = 8192,
    val history: Int = 24,
    val theme: Theme = Theme.SYSTEM,
    val dynamicColors: Boolean = false,
    val useMemory: Boolean = true,
    val palette: Palette = Palette.IRIS,
    val font: AppFont = AppFont.SYSTEM,
    val voice: Voice = Voice.NORMAL,
    val motion: Boolean = true,
    val autoMemory: Boolean = true,
    val syncLauncherIcon: Boolean = false,
) {
    fun endpoint() = Endpoint(host, port, https)
}

class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val lock = Mutex()
    private val state = MutableStateFlow(
        runCatching { gson.fromJson(preferences.getString("profile", null), Settings::class.java) }
            .getOrNull() ?: Settings(),
    )
    val data = state.asStateFlow()
    val hasKey: Boolean get() = preferences.contains("secret")

    suspend fun save(settings: Settings, newKey: String, removeKey: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (settings.host.isNotEmpty()) settings.endpoint().url("models")
            val editor = preferences.edit().putString("profile", gson.toJson(settings))
            when {
                newKey.isNotEmpty() -> editor.putString("secret", encrypt(newKey, settings.endpoint()))
                removeKey || state.value.endpoint() != settings.endpoint() -> editor.remove("secret")
            }
            check(editor.commit()) { "Не удалось записать настройки." }
            state.value = settings
        }
    }

    suspend fun credentials(settings: Settings): String = withContext(Dispatchers.IO) {
        lock.withLock {
            check(state.value.endpoint() == settings.endpoint()) { "Адрес сервера изменился. Повтори действие." }
            val saved = preferences.getString("secret", null) ?: return@withLock ""
            try {
                val parts = saved.split('.')
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, decode(parts[0])))
                cipher.updateAAD(settings.endpoint().url("models").toString().toByteArray())
                cipher.doFinal(decode(parts[1])).toString(Charsets.UTF_8)
            } catch (error: Exception) {
                throw IllegalStateException("Не удалось открыть API-ключ. Введи его заново в настройках.", error)
            }
        }
    }

    private fun encrypt(value: String, endpoint: Endpoint): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(endpoint.url("models").toString().toByteArray())
        return encode(cipher.iv) + "." + encode(cipher.doFinal(value.toByteArray()))
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(KEY_ALIAS, null) as? SecretKey) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
            }.generateKey()
    }

    private fun encode(value: ByteArray) = Base64.encodeToString(value, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)

    private companion object { const val KEY_ALIAS = "limen-api-secret-v1" }
}
