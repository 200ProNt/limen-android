package app.limen.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import android.content.ClipData
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.limen.chat.database.Chat
import app.limen.chat.database.Message
import app.limen.chat.inference.Turn
import app.limen.chat.settings.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun LimenScreen(vm: ChatViewModel) {
    val profile by vm.settings.collectAsStateWithLifecycle()
    val chats by vm.chats.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val allMessages by vm.messages.collectAsStateWithLifecycle()
    val connection by vm.connection.collectAsStateWithLifecycle()
    val preferred by vm.preferredModel.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val chat = chats.find { it.id == selected }
    val messages = allMessages.filter { it.chatId == selected }
    val currentModel = vm.modelFor(chat, connection.models, preferred)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf("chat") }

    LaunchedEffect(lifecycle, vm) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                vm.refresh()
                delay(30_000)
            }
        }
    }
    LaunchedEffect(notice) {
        val text = notice ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        if (vm.notice.value == text) vm.notice.value = null
    }
    BackHandler(page != "chat") { page = if (page == "memory") "settings" else "chat" }

    LimenTheme(profile) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                val wide = maxWidth >= 760.dp
                AnimatedContent(
                    page, transitionSpec = { fadeIn(tween(190)) togetherWith fadeOut(tween(110)) },
                    label = "navigation",
                ) { route ->
                    when (route) {
                        "settings" -> SettingsScreen(
                            profile, vm.hasKey, connection, { page = "chat" }, { page = "memory" },
                            { vm.refresh(force = true) }, vm::saveSettings,
                        )
                        "memory" -> MemoryScreen(vm, onBack = { page = "settings" })
                        else -> {
                            val history: @Composable () -> Unit = {
                                History(
                                    vm, selected, busy,
                                    openChat = { id -> vm.select(id); scope.launch { drawer.close() } },
                                    settings = { page = "settings"; scope.launch { drawer.close() } },
                                )
                            }
                            val conversation: @Composable () -> Unit = {
                                key(selected) { ChatScreen(
                                    profile, chat, messages, connection, currentModel, busy,
                                    showMenu = !wide, onMenu = { scope.launch { drawer.open() } },
                                    onSettings = { page = "settings" }, onRefresh = { vm.refresh(force = true) },
                                    onModel = vm::selectModel, onStop = vm::stop,
                                    onTurn = { turn, onStored -> vm.generate(turn, currentModel, onStored) },
                                    saveMemory = { text, done -> vm.saveMemory(null, text, done) },
                                    modifier = Modifier.fillMaxSize(),
                                ) }
                            }
                            if (wide) {
                                Row(Modifier.fillMaxSize()) {
                                    Box(Modifier.width(300.dp).fillMaxHeight()) { history() }
                                    VerticalDivider()
                                    Box(Modifier.weight(1f).fillMaxHeight()) { conversation() }
                                }
                            } else {
                                ModalNavigationDrawer(
                                    drawerState = drawer,
                                    gesturesEnabled = drawer.isOpen,
                                    drawerContent = {
                                        ModalDrawerSheet(
                                            modifier = Modifier.widthIn(max = 326.dp),
                                            drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                            windowInsets = WindowInsets(0, 0, 0, 0),
                                        ) { history() }
                                    },
                                ) { conversation() }
                            }
                        }
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp))
            }
        }
    }
}

@Composable
internal fun BrandMark(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    Canvas(modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(15.dp))) {
        fun slash(start: Offset, end: Offset) =
            drawLine(color, start, end, size.width * .083f, StrokeCap.Round)
        slash(Offset(size.width * .31f, size.height * .68f), Offset(size.width * .49f, size.height * .27f))
        slash(Offset(size.width * .51f, size.height * .76f), Offset(size.width * .69f, size.height * .35f))
    }
}

@Composable
private fun History(
    vm: ChatViewModel,
    selected: Long?,
    busy: Boolean,
    openChat: (Long?) -> Unit,
    settings: () -> Unit,
) {
    val query by vm.query.collectAsStateWithLifecycle()
    val matches by vm.matches.collectAsStateWithLifecycle()
    var rename by remember { mutableStateOf<Chat?>(null) }
    var delete by remember { mutableStateOf<Chat?>(null) }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 15.dp, vertical = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(40.dp))
            Text("Limen", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = settings) { Icon(Icons.Default.Settings, "Настройки") }
        }
        FilledTonalButton(
            onClick = { vm.query.value = ""; openChat(null); vm.newChat() },
            modifier = Modifier.fillMaxWidth().height(47.dp),
        ) {
            Icon(Icons.Default.Add, null, Modifier.size(19.dp))
            Spacer(Modifier.width(9.dp))
            Text("Новый чат")
        }
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            query, { vm.query.value = it }, Modifier.fillMaxWidth(), placeholder = { Text("Поиск по чатам") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (query.isNotBlank()) {
                { IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Default.Close, "Очистить поиск") } }
            } else null,
            shape = RoundedCornerShape(18.dp), singleLine = true,
        )
        Text(
            "История", Modifier.padding(start = 10.dp, top = 22.dp, bottom = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (matches.isEmpty()) {
            Text(
                if (query.isBlank()) "Здесь появятся твои чаты" else "Чаты не найдены",
                Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(matches, key = { it.id }) { item ->
                var menu by remember { mutableStateOf(false) }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected == item.id) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.title,
                            Modifier.weight(1f).clickable { openChat(item.id) }.padding(start = 12.dp, top = 14.dp, bottom = 14.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Действия с чатом") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Переименовать") }, { menu = false; rename = item })
                                DropdownMenuItem({ Text("Удалить") }, { menu = false; delete = item }, enabled = !busy)
                            }
                        }
                    }
                }
            }
        }
    }
    rename?.let { item ->
        TextEditor("Название чата", item.title, 100, true, dismiss = { rename = null }) {
            vm.rename(item.id, it)
            rename = null
        }
    }
    delete?.let { item ->
        Confirm("Удалить чат?", "«${item.title}» и его сообщения будут удалены.", { delete = null }) {
            vm.delete(item.id)
            delete = null
        }
    }
}

@Composable
private fun ChatScreen(
    profile: Settings,
    chat: Chat?,
    messages: List<Message>,
    connection: Connection,
    model: String,
    busy: Boolean,
    showMenu: Boolean,
    onMenu: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onModel: (String) -> Unit,
    onStop: () -> Unit,
    onTurn: (Turn, (Long) -> Unit) -> Unit,
    saveMemory: (String, () -> Unit) -> Unit,
    modifier: Modifier,
) {
    var modelsOpen by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Message?>(null) }
    var memory by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Turn?>(null) }
    var draft by rememberSaveable(chat?.id) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp).heightIn(min = 60.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showMenu) IconButton(onClick = onMenu) { Icon(Icons.Default.Menu, "История чатов") }
            Column(Modifier.weight(1f).padding(start = if (showMenu) 2.dp else 13.dp)) {
                Text(
                    chat?.title ?: "Limen", style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                ServerStatus(profile, connection, if (profile.host.isBlank()) onSettings else onRefresh)
            }
            Box {
                val modelLabel = when {
                    model.isBlank() -> "Модель"
                    model.length > 23 -> model.take(20) + "…"
                    else -> model
                }
                TextButton(onClick = { modelsOpen = true }, enabled = !busy) {
                    Text(modelLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(" ⌄", modifier = Modifier.clearAndSetSemantics {})
                }
                DropdownMenu(modelsOpen, { modelsOpen = false }) {
                    if (connection.models.isEmpty()) {
                        DropdownMenuItem(
                            { Text(if (connection.online) "Нет доступных моделей" else "Подключить LM Studio") },
                            { modelsOpen = false; onSettings() },
                        )
                    }
                    connection.models.forEach { id ->
                        DropdownMenuItem(
                            { Text(id, fontWeight = if (id == model) FontWeight.Bold else FontWeight.Normal) },
                            { modelsOpen = false; onModel(id) },
                        )
                    }
                    DropdownMenuItem({ Text("Обновить список") }, { modelsOpen = false; onRefresh() })
                }
            }
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Настройки") }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .7f))
        Box(Modifier.weight(1f).widthIn(max = 820.dp).fillMaxWidth()) {
            if (messages.isEmpty()) {
                EmptyChat(profile, connection, onSettings, onRefresh)
            } else {
                val state = androidx.compose.foundation.lazy.rememberLazyListState()
                val scope = rememberCoroutineScope()
                val showJump by remember(state) {
                    derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 120 }
                }
                LazyColumn(
                    Modifier.fillMaxSize(), state = state, reverseLayout = true,
                    contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 18.dp, bottom = 17.dp),
                    verticalArrangement = Arrangement.spacedBy(19.dp),
                ) {
                    items(messages.asReversed(), key = { it.id }) { message ->
                        MessageItem(
                            message, profile, busy,
                            onEdit = { edit = message },
                            onRetry = {
                                val turn = Turn.Retry(message.id)
                                if (message.id != messages.last().id) pending = turn else onTurn(turn) {}
                            },
                            onMemory = { memory = message.content.take(4000) },
                        )
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = showJump,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
                ) {
                    FilledTonalButton(onClick = { scope.launch { state.animateScrollToItem(0) } }) { Text("К последнему ↓") }
                }
            }
        }
        Surface(
            Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 4.dp),
            shape = RoundedCornerShape(23.dp), color = colors.surfaceContainerLow,
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Row(Modifier.padding(end = 7.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                TextField(
                    draft, { draft = it }, Modifier.weight(1f), maxLines = 6,
                    placeholder = { Text("Напиши сообщение") },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                )
                FilledIconButton(
                    onClick = {
                        if (busy) onStop()
                        else {
                            val sent = draft
                            keyboard?.hide()
                            onTurn(Turn.Send(sent)) { if (draft == sent) draft = "" }
                        }
                    },
                    enabled = busy || draft.isNotBlank(),
                    modifier = Modifier.padding(bottom = 4.dp).size(46.dp),
                ) {
                    if (busy) Box(
                        Modifier.size(15.dp).background(colors.onPrimary, RoundedCornerShape(3.dp))
                            .semantics { contentDescription = "Остановить генерацию" },
                    ) else Icon(Icons.AutoMirrored.Filled.Send, "Отправить", Modifier.size(21.dp))
                }
            }
        }
    }
    edit?.let { message ->
        TextEditor("Редактировать сообщение", message.content, Int.MAX_VALUE, false, { edit = null }) {
            val turn = Turn.Edit(message.id, it)
            edit = null
            if (messages.any { it.role == "user" && it.id > message.id }) pending = turn else onTurn(turn) {}
        }
    }
    memory?.let { value ->
        TextEditor("Добавить в память", value, 4000, false, { memory = null }) { text ->
            saveMemory(text) { memory = null }
        }
    }
    pending?.let { turn ->
        Confirm(
            "Обновить этот ответ?",
            "Сообщения после выбранного запроса будут удалены из чата.",
            { pending = null }, confirmLabel = "Продолжить",
        ) {
            onTurn(turn) {}
            pending = null
        }
    }
}

@Composable
private fun EmptyChat(profile: Settings, connection: Connection, settings: () -> Unit, refresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMark(Modifier.size(62.dp))
        Spacer(Modifier.height(17.dp))
        Text(profile.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(9.dp))
        Text(
            when {
                profile.host.isBlank() -> "Подключи LM Studio на своём компьютере"
                connection.online && connection.models.isEmpty() -> "Загрузи модель в LM Studio"
                connection.online -> "Что обсудим?"
                connection.checking -> "Проверяю подключение…"
                else -> connection.error ?: "LM Studio пока недоступен"
            },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (profile.host.isBlank()) {
            Spacer(Modifier.height(20.dp))
            FilledTonalButton(onClick = settings) { Text("Подключить сервер") }
        } else if (!connection.online && !connection.checking) {
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = refresh) { Text("Проверить сеть") }
        }
    }
}

@Composable
internal fun ServerStatus(profile: Settings, connection: Connection, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = when {
        profile.host.isBlank() -> "Сервер не настроен"
        connection.online -> "Сервер доступен"
        connection.checking -> "Проверка…"
        else -> "Нет соединения"
    }
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(if (connection.online) colors.primary else colors.outline, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun MessageItem(
    item: Message,
    profile: Settings,
    busy: Boolean,
    onEdit: () -> Unit,
    onRetry: () -> Unit,
    onMemory: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val colors = MaterialTheme.colorScheme
    var reasoning by rememberSaveable(item.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val copy: (String) -> Unit = {
        val value = it
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Limen", value))) }
    }
    if (item.role == "user") {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Surface(
                shape = RoundedCornerShape(topStart = 21.dp, topEnd = 21.dp, bottomStart = 21.dp, bottomEnd = 6.dp),
                color = colors.secondaryContainer, modifier = Modifier.fillMaxWidth(.87f),
            ) {
                SelectionContainer { Text(item.content, Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) }
            }
            Row {
                TextButton(onClick = onEdit, enabled = !busy) { Text("Изменить") }
                TextButton(onClick = onMemory) { Text("В память") }
            }
        }
        return
    }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).background(colors.primaryContainer, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(profile.avatar, color = colors.onPrimaryContainer, modifier = Modifier.clearAndSetSemantics {}, maxLines = 1)
            }
            Text(profile.name, Modifier.weight(1f).padding(start = 9.dp), fontWeight = FontWeight.SemiBold)
            if (item.status == "streaming") {
                CircularProgressIndicator(Modifier.size(16.dp).semantics { stateDescription = "Генерация" }, strokeWidth = 2.dp)
                Spacer(Modifier.width(9.dp))
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Действия с ответом") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Копировать ответ") }, { menu = false; copy(item.content) }, enabled = item.content.isNotEmpty())
                    DropdownMenuItem({ Text("Повторить генерацию") }, { menu = false; onRetry() }, enabled = !busy)
                    DropdownMenuItem({ Text("Добавить в память") }, { menu = false; onMemory() }, enabled = item.content.isNotBlank())
                }
            }
        }
        if (item.reasoning.isNotBlank()) {
            Surface(shape = RoundedCornerShape(15.dp), color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 10.dp)) {
                    TextButton(onClick = { reasoning = !reasoning }) {
                        Text(if (reasoning) "Свернуть рассуждения ↑" else "Рассуждения ↓")
                    }
                    AnimatedVisibility(reasoning) {
                        SelectionContainer {
                            Text(item.reasoning, Modifier.padding(start = 9.dp, end = 9.dp, bottom = 13.dp), color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (item.content.isNotEmpty()) RichMessage(item.content, copy, Modifier.padding(top = 7.dp))
        if (item.status == "streaming" && item.content.isEmpty() && item.reasoning.isEmpty()) {
            Text("Ожидаю ответ…", Modifier.padding(vertical = 9.dp), color = colors.onSurfaceVariant)
        }
        if (item.status == "error" || item.status == "stopped") {
            Text(
                if (item.status == "error") item.issue else "Генерация остановлена",
                Modifier.padding(top = 7.dp),
                color = if (item.status == "error") colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onRetry, enabled = !busy) { Text("Повторить") }
        }
        val metrics = listOfNotNull(
            item.elapsedMs?.let { String.format(Locale.getDefault(), "%.1f с", it / 1000.0) },
            item.promptTokens?.let { "$it вход." },
            item.completionTokens?.let { "$it вых." },
            item.totalTokens?.let { "$it всего" },
            item.completionTokens?.takeIf { item.status == "complete" && it > 0 }?.let { n ->
                item.elapsedMs?.takeIf { it > 0 }?.let { ms ->
                    String.format(Locale.getDefault(), "%.1f ток/с в среднем", n * 1000.0 / ms)
                }
            },
        )
        if (metrics.isNotEmpty() && item.status != "streaming") {
            Text(metrics.joinToString("  ·  "), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
internal fun PageTitle(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 61.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun TextEditor(
    title: String, initial: String, maxLength: Int, singleLine: Boolean, dismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { if (it.length <= maxLength) text = it }, Modifier.fillMaxWidth(),
                singleLine = singleLine, minLines = if (singleLine) 1 else 3, maxLines = if (singleLine) 1 else 8,
            )
        },
        confirmButton = { TextButton({ onSave(text.trim()) }, enabled = text.isNotBlank()) { Text("Сохранить") } },
        dismissButton = { TextButton(dismiss) { Text("Отмена") } },
    )
}

@Composable
internal fun Confirm(
    title: String, body: String, dismiss: () -> Unit, confirmLabel: String = "Удалить", confirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton(confirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(dismiss) { Text("Отмена") } },
    )
}

