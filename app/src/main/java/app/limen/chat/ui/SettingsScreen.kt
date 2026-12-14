package app.limen.chat.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import app.limen.chat.R
import app.limen.chat.settings.LauncherIcon
import app.limen.chat.settings.AppFont
import app.limen.chat.settings.Palette
import app.limen.chat.settings.Voice
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.style.TextOverflow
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
    onRefresh: () -> Unit,
    save: (Settings, String, Boolean, () -> Unit) -> Unit,
    vm: ChatViewModel,
) {
    val app = LocalContext.current.applicationContext
    var installedIcon by remember { mutableStateOf(LauncherIcon.current(app)) }
    var manualIcon by rememberSaveable(installedIcon) { mutableStateOf(installedIcon) }
    var syncIcon by rememberSaveable(profile) { mutableStateOf(profile.syncLauncherIcon) }
    var host by rememberSaveable(profile) { mutableStateOf(profile.host) }
    var port by rememberSaveable(profile) { mutableStateOf(profile.port.toString()) }
    var https by rememberSaveable(profile) { mutableStateOf(profile.https) }
    var key by remember { mutableStateOf("") }
    var removeKey by remember { mutableStateOf(false) }
    var name by rememberSaveable(profile) { mutableStateOf(profile.name) }
    var avatar by rememberSaveable(profile) { mutableStateOf(profile.avatar) }
    val launcher = if (syncIcon) LauncherIcon.entries.find { it.symbol == avatar } ?: LauncherIcon.Harmony else manualIcon
    var prompt by rememberSaveable(profile) { mutableStateOf(profile.systemPrompt) }
    var temperature by rememberSaveable(profile) { mutableStateOf(profile.temperature.toString()) }
    var topP by rememberSaveable(profile) { mutableStateOf(profile.topP.toString()) }
    var maxTokens by rememberSaveable(profile) { mutableStateOf(profile.maxTokens.toString()) }
    var context by rememberSaveable(profile) { mutableStateOf(profile.context.toString()) }
    var history by rememberSaveable(profile) { mutableStateOf(profile.history.toString()) }
    var theme by rememberSaveable(profile) { mutableStateOf(profile.theme) }
    var dynamic by rememberSaveable(profile) { mutableStateOf(profile.dynamicColors) }
    val projectId by vm.projectId.collectAsStateWithLifecycle()
    var autoMemory by rememberSaveable(profile) { mutableStateOf(profile.autoMemory) }
    var useMemory by rememberSaveable(profile) { mutableStateOf(profile.useMemory) }
    var section by rememberSaveable { mutableStateOf(Section.HOME) }
    var memoryParent by rememberSaveable { mutableStateOf(Section.ASSISTANT) }
    var editing by rememberSaveable { mutableStateOf(profile.host.isBlank()) }
    var font by rememberSaveable(profile) { mutableStateOf(profile.font) }
    var palette by rememberSaveable(profile) { mutableStateOf(profile.palette) }
    var motion by rememberSaveable(profile) { mutableStateOf(profile.motion) }
    var voice by rememberSaveable(profile) { mutableStateOf(profile.voice) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    val serverChanged = host.trim() != profile.host || port.toIntOrNull() != profile.port || https != profile.https
    val needsCheck = serverChanged || key.isNotBlank() || removeKey

    val preview = profile.copy(theme = theme, palette = palette, font = font, dynamicColors = dynamic, motion = motion,
        syncLauncherIcon = syncIcon,
        name = name, avatar = avatar, voice = voice, autoMemory = autoMemory, useMemory = useMemory, systemPrompt = prompt)
    val dirty = launcher != installedIcon || needsCheck || preview != profile || temperature != profile.temperature.toString() ||
        topP != profile.topP.toString() || maxTokens != profile.maxTokens.toString() ||
        context != profile.context.toString() || history != profile.history.toString()
    var discard by rememberSaveable { mutableStateOf(false) }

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
            val updated = preview.copy(
                host = host.trim(), port = portValue, https = https, name = name.trim().ifBlank { "Limen" },
                systemPrompt = prompt.trim(), temperature = temperatureValue, topP = topPValue,
                maxTokens = maxTokensValue, context = contextValue, history = historyValue,
            )
            if (updated.host.isNotEmpty()) updated.endpoint().url("models")
            val requestedIcon = launcher
            save(updated, key.trim(), removeKey) {
                key = ""
                removeKey = false
                if (requestedIcon != installedIcon) {
                    try {
                        requestedIcon.applyTo(app)
                        installedIcon = requestedIcon
                    } catch (_: RuntimeException) {
                        error = "Настройки сохранены, но значок изменить не удалось. Попробуй ещё раз."
                    }
                }
                saved = error == null
            }
        } catch (e: IllegalArgumentException) {
            error = e.message
        }
    }

    fun back() {
        when (section) {
            Section.HOME -> if (dirty) discard = true else onBack()
            Section.MEMORY -> section = memoryParent
            else -> section = Section.HOME
        }
    }
    BackHandler { back() }
    LimenTheme(preview) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (discard) Confirm("Выйти без сохранения?", "Изменения настроек будут потеряны.", { discard = false }, "Выйти") {
                discard = false
                onBack()
            }
            if (section == Section.MEMORY) {
                MemoryScreen(vm, ::back)
            } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 630.dp).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                    Text(section.title, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = ::submit) { Text("Сохранить") }
                }
                error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
                if (saved && error == null && !dirty) Hint("Настройки сохранены")
                AnimatedContent(section, label = "Настройки", modifier = Modifier.weight(1f)) { screen ->
                    val colors = MaterialTheme.colorScheme
                    Column(Modifier.widthIn(max = 630.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (screen) {
                            Section.ASSISTANT -> {
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                    ProfileAvatar(avatar, 88)
                                    Text(name.ifBlank { "Limen" }, style = MaterialTheme.typography.headlineMedium,
                                        modifier = Modifier.padding(vertical = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    IconChoices(avatar, false) { avatar = it.symbol }
                                    if (syncIcon) Hint("После сохранения изменится и значок приложения.")
                                }
                                OutlinedTextField(name, { name = it.take(36) }, Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(20.dp), label = { Text("Имя") }, singleLine = true)
                                Caption("Стиль ответов")
                                Choices(Voice.entries, voice, { it.label }, { voice = it }, columns = 2)
                                Hint(voice.instruction.ifBlank { "Стиль определяют модель и твои инструкции." })
                                OutlinedTextField(prompt, { prompt = it.take(32_000) }, Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(20.dp), label = { Text("Системный промпт") },
                                    placeholder = { Text("Например, объясняй новые термины и приводи примеры на Kotlin.") },
                                    minLines = 3, maxLines = 8)
                                LimenPanel {
                                    Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                                        Toggle("Использовать память", useMemory) { useMemory = it }
                                        if (useMemory) {
                                            Toggle("Автопамять", autoMemory) { autoMemory = it }
                                            if (autoMemory) Hint("После ответа модель отдельным запросом выбирает факт из твоего сообщения. Не отправляй секреты.")
                                        }
                                        Hint(if (projectId == null) "Сейчас открыта общая память." else "Сейчас открыта память проекта.")
                                        TextButton({ memoryParent = Section.ASSISTANT; section = Section.MEMORY }) { Text("Управление воспоминаниями") }
                                    }
                                }
                            }
                            Section.LOOK -> {
                                LimenPanel {
                                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            HarmonyMotion(motion) { ProfileAvatar(avatar, 32) }
                                            Text(name.ifBlank { "Limen" }, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
                                        }
                                        Text("Что обсудим сегодня?", style = MaterialTheme.typography.headlineMedium)
                                        Text("Так будут выглядеть ответы в чате.", color = colors.onSurfaceVariant)
                                    }
                                }
                                Caption("Значок приложения")
                                Toggle("Синхронизировать с аватаром", syncIcon) { syncIcon = it }
                                if (syncIcon) {
                                    Hint("На рабочем столе будет «${launcher.label}». Изменить аватар можно в разделе «Ассистент».")
                                } else {
                                    IconChoices(manualIcon.symbol, true) { manualIcon = it }
                                    Hint("На рабочем столе значок обновится после сохранения.")
                                }
                                Caption("Режим")
                                Choices(Theme.entries, theme, { it.label }, { theme = it }, columns = 2)
                                Caption("Палитра")
                                val night = colors.surface.luminance() < .4f
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Palette.entries.forEach { option ->
                                        val chosen = option == palette && !dynamic
                                        val accent = option.accent(night)
                                        Column(Modifier.widthIn(min = 60.dp).clip(RoundedCornerShape(16.dp))
                                            .selectable(chosen) { palette = option; dynamic = false }.padding(vertical = 5.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally) {
                                            Box(Modifier.size(44.dp).border(2.dp, if (chosen) accent else Color.Transparent, CircleShape)
                                                .padding(5.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
                                                if (chosen) Icon(Icons.Default.Check, null, Modifier.size(19.dp), tint = colors.surface)
                                            }
                                            Text(option.label, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                if (android.os.Build.VERSION.SDK_INT >= 31) Toggle("Цвета Material You", dynamic) { dynamic = it }
                                Caption("Шрифт")
                                Choices(AppFont.entries, font, { it.label }, { font = it }, columns = 3)
                                Toggle("Анимация аватаров", motion) { motion = it }
                            }
                            Section.HOME -> {
                                LimenPanel {
                                    Row(Modifier.fillMaxWidth().clickable { section = Section.ASSISTANT }.padding(18.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        ProfileAvatar(avatar, 64)
                                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                            Text(name.ifBlank { "Limen" }, style = MaterialTheme.typography.headlineMedium,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("Ассистент", color = colors.onSurfaceVariant)
                                        }
                                        Icon(Icons.Default.Edit, "Изменить профиль", tint = colors.primary)
                                    }
                                }
                                LimenPanel {
                                    Entry("Оформление", "${if (dynamic) "Material You" else palette.label} · ${font.label}", { section = Section.LOOK }) {
                                        Box(Modifier.size(21.dp).background(colors.primary, CircleShape))
                                    }
                                    DividerLine()
                                    Entry("Генерация", "Контекст $context · Ответ до $maxTokens", { section = Section.GENERATION }) { Sliders() }
                                    DividerLine()
                                    Entry("Чаты и память", "Воспоминания, экспорт и импорт", { section = Section.DATA }) { Icon(Icons.Default.Refresh, null) }
                                }
                                LimenPanel {
                                    Column(Modifier.fillMaxWidth().animateContentSize(tween(220)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            ProfileAvatar(avatar, 42)
                                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                                Text("LM Studio", style = MaterialTheme.typography.titleMedium)
                                                if (profile.host.isNotBlank()) Text("${profile.host}:${profile.port}",
                                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                            }
                                            IconButton({ editing = !editing }) {
                                                Icon(if (editing) Icons.Default.KeyboardArrowUp else Icons.Default.Edit, "Параметры сервера")
                                            }
                                        }
                                        if (needsCheck) Hint("Сохрани изменения для проверки связи.")
                                        else if (profile.host.isNotBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    ServerStatus(profile, connection)
                                                    if (connection.online && !connection.checking) Hint("Доступных моделей: ${connection.models.size}")
                                                }
                                                if (!connection.checking) OutlinedButton(onClick = onRefresh) {
                                                    Text(if (connection.error == null) "Проверить" else "Повторить")
                                                }
                                            }
                                            if (connection.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                                            connection.error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodyMedium) }
                                        }
                                    }
                                }
                                AnimatedVisibility(editing) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                        if (hasKey && serverChanged) {
                                            Hint("При смене адреса старый ключ будет удалён. При необходимости введи ключ для нового адреса.")
                                        }
                                    }
                                }
                            }
                            Section.GENERATION -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    NumberInput("Temperature", temperature, { temperature = it }, Modifier.weight(1f), decimal = true)
                                    NumberInput("Top-p", topP, { topP = it }, Modifier.weight(1f), decimal = true)
                                }
                                NumberInput("Максимум токенов ответа", maxTokens, { maxTokens = it }, Modifier.fillMaxWidth())
                                NumberInput("Лимит контекста клиента", context, { context = it }, Modifier.fillMaxWidth())
                                NumberInput("Предыдущие запросы в истории", history, { history = it }, Modifier.fillMaxWidth())
                                Hint("Клиент оценивает объём по тексту и сохраняет место для ответа. Размер контекста модели задаётся в LM Studio.")
                            }
                            Section.DATA -> {
                                LimenPanel {
                                    Entry("Управление воспоминаниями", "Просмотр и редактирование", {
                                        memoryParent = Section.DATA
                                        section = Section.MEMORY
                                    }) { Icon(Icons.AutoMirrored.Filled.List, null) }
                                }
                                Caption("Резервная копия")
                                BackupSection(vm)
                            }
                            Section.MEMORY -> Unit
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupSection(vm: ChatViewModel) {
    val working by vm.transferring.collectAsStateWithLifecycle()
    val generating by vm.busy.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let { uri -> vm.transfer(uri, restoring = false) }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let { uri -> vm.transfer(uri, restoring = true) }
    }
    Hint("JSON содержит проекты, инструкции, переписку, рассуждения и память без шифрования. Настройки и API-ключ в копию не входят.")
    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (generating) Hint("Перенос будет доступен после завершения ответа.")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ export.launch("Limen-${java.time.LocalDate.now()}.json") }, Modifier.weight(1f), enabled = !working && !generating) {
            Text("Экспорт")
        }
        OutlinedButton({ confirm = true }, Modifier.weight(1f), enabled = !working && !generating) {
            Text("Импорт")
        }
    }
    if (confirm) Confirm(
        "Добавить чаты и память?",
        "Текущие записи сохранятся. Повторный импорт создаст дубликаты. Используй только свои копии — инструкции проектов и память влияют на ответы.",
        { confirm = false }, "Выбрать файл",
    ) {
        confirm = false
        restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }
}

private fun Modifier.avatarDescription(description: String): Modifier =
    this.semantics { contentDescription = description }

@Composable
internal fun MemoryScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val records by vm.memories.collectAsStateWithLifecycle()
    val projectId by vm.projectId.collectAsStateWithLifecycle()
    val projects by vm.projects.collectAsStateWithLifecycle()
    val items = records.filter { it.projectId == projectId }
    var edit by remember { mutableStateOf<Memory?>(null) }
    var delete by remember { mutableStateOf<Memory?>(null) }
    var adding by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle("Память", onBack)
        HorizontalDivider()
        Column(Modifier.widthIn(max = 630.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Hint(if (projectId == null) "Факты доступны в чатах без проекта." else "Память проекта «${projects.find { it.id == projectId }?.name.orEmpty()}»")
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

private enum class Section(val title: String) {
    HOME("Настройки"), ASSISTANT("Ассистент"), LOOK("Оформление"), GENERATION("Генерация"), DATA("Чаты и память"), MEMORY("Память")
}

@Composable
private fun IconChoices(selected: String, launcher: Boolean, choose: (LauncherIcon) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LauncherIcon.entries.forEach { icon ->
            val chosen = selected == icon.symbol
            Box(Modifier.size(50.dp).clip(CircleShape)
                .background(if (chosen) colors.secondaryContainer else colors.surfaceContainer)
                .border(if (chosen) 2.dp else 1.dp, if (chosen) colors.primary else colors.outlineVariant, CircleShape)
                .selectable(chosen) { choose(icon) }
                .avatarDescription(if (launcher) "Значок " + icon.label else icon.label),
                contentAlignment = Alignment.Center) {
                if (launcher) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(colorResource(R.color.launcher_background)),
                        contentAlignment = Alignment.Center) {
                        Image(painterResource(icon.mark), null, Modifier.requiredSize(63.dp))
                    }
                } else ProfileAvatar(icon.symbol, 26)
            }
        }
    }
}

@Composable
internal fun ProfileAvatar(symbol: String, diameter: Int) {
    if (symbol == "✦") {
        Harmony(Modifier.size(diameter.dp))
        return
    }
    val color = MaterialTheme.colorScheme.primary
    val phase = LocalHarmonyPhase.current
    Canvas(Modifier.size(diameter.dp).graphicsLayer {
        rotationZ = if (symbol == "☾") 5f * kotlin.math.sin(Math.toRadians(phase.value.toDouble() * 8)).toFloat() else phase.value
    }) {
        val d = size.minDimension
        val pen = Stroke((d * .011f).coerceAtLeast(.95f))
        val lines = if (diameter < 40) 8 else 14
        when (symbol) {
            "◐" -> {
                repeat(6) { i ->
                    rotate(i * 30f) {
                        drawOval(color, Offset(.05f*d, .33f*d), Size(.9f*d, .34f*d), style = pen)
                    }
                }
                drawCircle(color, .085f*d)
            }
            "☾" -> repeat(lines) { i ->
                val t = i.toFloat() / (lines - 1)
                val w = d * (.29f + .16f * kotlin.math.sin(t * Math.PI).toFloat())
                val path = Path().apply {
                    moveTo(d/2 - w, d * (.19f + .55f*t))
                    cubicTo(d*.4f, d*(.85f + t*.45f), d*.6f, d*(-.3f + .45f*t), d/2 + w, d*(.26f + .55f*t))
                }
                drawPath(path, color, style = pen)
            }
            "✿" -> repeat(12) { i ->
                rotate(i * 30f) {
                    drawOval(color, Offset(.38f*d, .035f*d), Size(.24f*d, .41f*d), style = pen)
                }
            }
            else -> repeat(lines) { i ->
                val r = d * (.45f - .29f*i/lines)
                rotate(i * 5f) {
                    drawRect(color, Offset(d/2 - r*.71f, d/2 - r*.71f), Size(r*1.42f, r*1.42f), style = pen)
                }
            }
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 6.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun DividerLine() {
    HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Entry(title: String, detail: String, open: () -> Unit, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 18.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides colors.primary) { icon() }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, choose: (T) -> Unit, columns: Int) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(columns).forEach { choices ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in choices) {
                    val chosen = choice == selected
                    val shape = RoundedCornerShape(20.dp)
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                        .background(if (chosen) colors.secondaryContainer else colors.surfaceContainer)
                        .border(1.dp, if (chosen) colors.primary else colors.outlineVariant, shape)
                        .selectable(chosen) { choose(choice) }.padding(horizontal = 5.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center) {
                        Text(label(choice), style = MaterialTheme.typography.labelLarge,
                            fontFamily = (choice as? AppFont)?.family, color = if (chosen) colors.primary else colors.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NumberInput(label: String, value: String, update: (String) -> Unit, modifier: Modifier, decimal: Boolean = false) {
    OutlinedTextField(
        value, { update(it.take(12)) }, modifier, singleLine = true, shape = RoundedCornerShape(18.dp), label = { Text(label) },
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
