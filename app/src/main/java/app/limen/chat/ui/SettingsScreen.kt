package app.limen.chat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.limen.chat.database.Memory
import app.limen.chat.settings.Settings
import app.limen.chat.settings.Theme

@Composable
internal fun SettingsScreen(
    profile: Settings,
    hasKey: Boolean,
    connection: Connection,
    onBack: () -> Unit,
    onMemory: () -> Unit,
    onRefresh: () -> Unit,
    save: (Settings, String, Boolean, () -> Unit) -> Unit,
) {
    var host by rememberSaveable(profile) { mutableStateOf(profile.host) }
    var port by rememberSaveable(profile) { mutableStateOf(profile.port.toString()) }
    var https by rememberSaveable(profile) { mutableStateOf(profile.https) }
    var key by remember { mutableStateOf("") }
    var removeKey by remember { mutableStateOf(false) }
    var name by rememberSaveable(profile) { mutableStateOf(profile.name) }
    var avatar by rememberSaveable(profile) { mutableStateOf(profile.avatar) }
    var prompt by rememberSaveable(profile) { mutableStateOf(profile.systemPrompt) }
    var temperature by rememberSaveable(profile) { mutableStateOf(profile.temperature.toString()) }
    var topP by rememberSaveable(profile) { mutableStateOf(profile.topP.toString()) }
    var maxTokens by rememberSaveable(profile) { mutableStateOf(profile.maxTokens.toString()) }
    var context by rememberSaveable(profile) { mutableStateOf(profile.context.toString()) }
    var history by rememberSaveable(profile) { mutableStateOf(profile.history.toString()) }
    var theme by rememberSaveable(profile) { mutableStateOf(profile.theme) }
    var dynamic by rememberSaveable(profile) { mutableStateOf(profile.dynamicColors) }
    var useMemory by rememberSaveable(profile) { mutableStateOf(profile.useMemory) }
    var themeMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    fun submit() {
        saved = false
        error = null
        try {
            val portValue = port.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: throw IllegalArgumentException("Порт должен быть от 1 до 65535.")
            val temperatureValue = temperature.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..2.0 }
                ?: throw IllegalArgumentException("Temperature должна быть от 0 до 2.")
            val topPValue = topP.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 && it <= 1.0 }
                ?: throw IllegalArgumentException("Top-p должен быть больше 0 и не больше 1.")
            val contextValue = context.toIntOrNull()?.takeIf { it in 256..2_000_000 }
                ?: throw IllegalArgumentException("Размер контекста должен быть от 256 до 2 000 000.")
            val maxTokensValue = maxTokens.toIntOrNull()?.takeIf { it > 0 && it <= contextValue - 128 }
                ?: throw IllegalArgumentException("Оставь минимум 128 единиц контекста для входного текста.")
            val historyValue = history.toIntOrNull()?.takeIf { it in 0..500 }
                ?: throw IllegalArgumentException("Укажи от 0 до 500 предыдущих запросов.")
            require(host.isNotBlank() || key.isBlank()) { "Укажи адрес сервера для API-ключа." }
            require(key.trim().all { it.code in 33..126 }) { "API-ключ должен состоять из печатных ASCII-символов без пробелов." }
            val updated = Settings(
                host.trim(), portValue, https, name.trim().ifBlank { "Limen" }, avatar, prompt.trim(),
                temperatureValue, topPValue, maxTokensValue, contextValue, historyValue, theme, dynamic, useMemory,
            )
            if (updated.host.isNotEmpty()) updated.endpoint().url("models")
            save(updated, key.trim(), removeKey) {
                key = ""
                removeKey = false
                saved = true
            }
        } catch (e: IllegalArgumentException) {
            error = e.message
        }
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle("Настройки", onBack)
        HorizontalDivider()
        Column(
            Modifier.weight(1f).widthIn(max = 630.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Сервер")
            OutlinedTextField(host, { host = it.take(253) }, Modifier.fillMaxWidth(), label = { Text("IP-адрес или имя") },
                placeholder = { Text("192.168.1.25 или 100.x.y.z") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            NumberInput("Порт", port, { port = it }, Modifier.fillMaxWidth())
            Toggle("HTTPS", https) { https = it }
            if (!https) Hint("HTTP передаёт запросы и ключ открытым текстом. Используй доверенную сеть или Tailscale.")
            OutlinedTextField(
                key, { key = it.take(1024); removeKey = false }, Modifier.fillMaxWidth(),
                label = { Text(if (hasKey && !removeKey) "Новый API-ключ" else "API-ключ") },
                placeholder = { Text(if (hasKey && !removeKey) "Ключ сохранён" else "Если включена аутентификация") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            if (hasKey) Toggle("Удалить сохранённый ключ", removeKey) { removeKey = it; if (it) key = "" }
            if (hasKey && (host.trim() != profile.host || port.toIntOrNull() != profile.port || https != profile.https)) {
                Hint("При смене адреса старый ключ будет удалён. При необходимости введи ключ для нового адреса.")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ServerStatus(profile, connection, onRefresh)
                if (profile.host.isNotEmpty()) TextButton(onClick = onRefresh, enabled = !connection.checking) { Text("Проверить связь") }
            }
            connection.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (connection.online) Hint("Доступных моделей: ${connection.models.size}")

            Section("Ассистент")
            OutlinedTextField(name, { name = it.take(36) }, Modifier.fillMaxWidth(), label = { Text("Имя") }, singleLine = true)
            Text("Аватар", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("✦", "◐", "☾", "✿", "🪐").forEachIndexed { index, choice ->
                    FilterChip(
                        selected = avatar == choice, onClick = { avatar = choice },
                        label = { Text(choice, modifier = Modifier.padding(vertical = 2.dp)) },
                        modifier = Modifier.heightIn(min = 48.dp)
                            .then(Modifier.avatarDescription(listOf("Искра", "Полукруг", "Луна", "Цветок", "Планета")[index])),
                    )
                }
            }
            OutlinedTextField(
                prompt, { prompt = it.take(32_000) }, Modifier.fillMaxWidth(), label = { Text("Системный промпт") },
                minLines = 3, maxLines = 8,
            )
            Toggle("Использовать общую память", useMemory) { useMemory = it }
            OutlinedButton(onClick = onMemory, modifier = Modifier.fillMaxWidth()) { Text("Управление воспоминаниями") }

            Section("Генерация")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberInput("Temperature", temperature, { temperature = it }, Modifier.weight(1f), decimal = true)
                NumberInput("Top-p", topP, { topP = it }, Modifier.weight(1f), decimal = true)
            }
            NumberInput("Максимум токенов ответа", maxTokens, { maxTokens = it }, Modifier.fillMaxWidth())
            NumberInput("Лимит контекста клиента", context, { context = it }, Modifier.fillMaxWidth())
            NumberInput("Предыдущие запросы в истории", history, { history = it }, Modifier.fillMaxWidth())
            Hint("Клиент оценивает объём по тексту и сохраняет место для ответа. Размер контекста модели задаётся в LM Studio.")

            Section("Оформление")
            Box {
                OutlinedButton(onClick = { themeMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(theme.label + " ⌄") }
                DropdownMenu(themeMenu, { themeMenu = false }) {
                    Theme.entries.forEach { option ->
                        DropdownMenuItem({ Text(option.label) }, { theme = option; themeMenu = false })
                    }
                }
            }
            Toggle("Системные цвета Material You", dynamic) { dynamic = it }
            Spacer(Modifier.height(9.dp))
        }
        HorizontalDivider()
        Column(Modifier.widthIn(max = 630.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (saved && error == null) Hint("Настройки сохранены")
            Button(onClick = ::submit, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)) { Text("Сохранить") }
        }
    }
}

private fun Modifier.avatarDescription(description: String): Modifier =
    this.semantics { contentDescription = description }

@Composable
internal fun MemoryScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val items by vm.memories.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<Memory?>(null) }
    var delete by remember { mutableStateOf<Memory?>(null) }
    var adding by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle("Память", onBack)
        HorizontalDivider()
        Column(Modifier.widthIn(max = 630.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Hint("Эти факты доступны ассистенту во всех чатах, пока включена общая память.")
            FilledTonalButton(onClick = { adding = true }, modifier = Modifier.padding(vertical = 12.dp)) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(6.dp))
                Text("Добавить воспоминание")
            }
            if (items.isEmpty()) Hint("Пока здесь пусто.")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { item ->
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(17.dp)) {
                        Column(Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, top = 13.dp, bottom = 3.dp)) {
                            Text(item.content)
                            Row {
                                TextButton(onClick = { edit = item }) { Text("Изменить") }
                                TextButton(onClick = { delete = item }) { Text("Удалить") }
                            }
                        }
                    }
                }
            }
        }
    }
    if (adding || edit != null) {
        TextEditor(
            if (adding) "Новое воспоминание" else "Изменить воспоминание", edit?.content.orEmpty(), 4000, false,
            dismiss = { adding = false; edit = null },
        ) { text -> vm.saveMemory(edit?.id, text) { adding = false; edit = null } }
    }
    delete?.let { item ->
        Confirm("Удалить воспоминание?", "Оно исчезнет из общей памяти ассистента.", { delete = null }) {
            vm.deleteMemory(item.id)
            delete = null
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(top = 9.dp), style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NumberInput(label: String, value: String, update: (String) -> Unit, modifier: Modifier, decimal: Boolean = false) {
    OutlinedTextField(
        value, { update(it.take(12)) }, modifier, singleLine = true, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
    )
}

@Composable
private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, change, modifier = Modifier.avatarDescription(label))
    }
}

