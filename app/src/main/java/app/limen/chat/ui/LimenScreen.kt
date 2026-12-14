package app.limen.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.Crossfade
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import android.content.ClipData
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
    val projects by vm.projects.collectAsStateWithLifecycle()
    val projectId by vm.projectId.collectAsStateWithLifecycle()
    val project = projects.find { it.id == projectId }
    val chat = chats.find { it.id == selected }
    val messages = allMessages.filter { it.chatId == selected }
    val choices by vm.reasoning.collectAsStateWithLifecycle()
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
    BackHandler(page != "chat") { page = "chat" }

    HarmonyMotion(profile.motion) {
        LimenTheme(profile) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                    val wide = maxWidth >= 760.dp
                    AnimatedContent(
                        page, transitionSpec = {
                            val direction = if (targetState == "chat") -1 else 1
                            (slideInHorizontally(tween(300)) { direction * it / 9 } + fadeIn(tween(240))) togetherWith
                                (slideOutHorizontally(tween(240)) { -direction * it / 12 } + fadeOut(tween(170)))
                        },
                        label = "navigation",
                    ) { route ->
                        when (route) {
                            "settings" -> SettingsScreen(
                                profile, vm.hasKey, connection, { page = "chat" },
                                { vm.refresh(force = true) }, vm::saveSettings, vm,
                            )
                            else -> {
                                val history: @Composable () -> Unit = {
                                    History(
                                        vm, selected, busy, profile.avatar,
                                        openChat = { id -> vm.select(id); scope.launch { drawer.close() } },
                                        settings = { page = "settings"; scope.launch { drawer.close() } },
                                    )
                                }
                                val conversation: @Composable () -> Unit = {
                                    key(selected, projectId) { ChatScreen(
                                        profile, chat, messages, connection, currentModel, busy, projectName = project?.name,
                                        showMenu = !wide, onMenu = { scope.launch { drawer.open() } },
                                        onSettings = { page = "settings" }, onRefresh = { vm.refresh(force = true) },
                                        onModel = vm::selectModel, choice = choices[currentModel], onMode = { vm.chooseReasoning(currentModel, it) }, onStop = vm::stop,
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
                                                modifier = Modifier.widthIn(max = 346.dp).padding(8.dp),
                                                drawerShape = RoundedCornerShape(32.dp),
                                                drawerContainerColor = MaterialTheme.colorScheme.surface,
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
}

internal val LocalHarmonyPhase = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

@Composable
internal fun HarmonyMotion(enabled: Boolean, content: @Composable () -> Unit) {
    val phase = if (enabled) {
        rememberInfiniteTransition(label = "Гармония").animateFloat(
            0f, 360f, infiniteRepeatable(tween(180_000, easing = LinearEasing)), label = "Поворот",
        )
    } else remember { mutableFloatStateOf(0f) }
    CompositionLocalProvider(LocalHarmonyPhase provides phase, content = content)
}

@Composable
internal fun Harmony(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val phase = LocalHarmonyPhase.current
    Canvas(modifier.graphicsLayer {
        val large = size.minDimension >= 55.dp.toPx()
        val angle = phase.value
        rotationZ = angle
        val wave = kotlin.math.sin(Math.toRadians(angle.toDouble() * 12)).toFloat()
        scaleX = 1f + wave * if (large) .019f else .009f
        scaleY = scaleX
    }) {
        val d = size.minDimension
        val count = if (d < 26.dp.toPx()) 14 else 22
        repeat(count) { i ->
            rotate(i * 148f / count - 30f) {
                drawOval(color.copy(alpha = .92f), Offset(d * .09f, d * .24f),
                    Size(d * .88f, d * .44f), style = Stroke((d * .009f).coerceAtLeast(.84f)))
            }
        }
    }
}

@Composable
internal fun LimenPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(28.dp), color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun Sliders() {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val unit = size.width / 24
        repeat(2) { row ->
            val y = (8 + 8 * row) * unit
            val x = (15 - 6 * row) * unit
            drawLine(ink, Offset(3 * unit, y), Offset(x - 2.5f * unit, y), 1.8f * unit, StrokeCap.Round)
            drawLine(ink, Offset(x + 2.5f * unit, y), Offset(21 * unit, y), 1.8f * unit, StrokeCap.Round)
            drawCircle(ink, 2.5f * unit, Offset(x, y), style = Stroke(1.8f * unit))
        }
    }
}

@Composable
private fun ActionMenu(open: Boolean, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = open, onDismissRequest = dismiss,
        shape = RoundedCornerShape(24.dp), containerColor = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant), shadowElevation = 0.dp,
        modifier = Modifier.widthIn(min = 220.dp), content = content,
    )
}

@Composable
private fun History(
    vm: ChatViewModel,
    selected: Long?,
    busy: Boolean,
    avatar: String,
    openChat: (Long?) -> Unit,
    settings: () -> Unit,
) {
    val query by vm.query.collectAsStateWithLifecycle()
    val allMatches by vm.matches.collectAsStateWithLifecycle()
    val projectId by vm.projectId.collectAsStateWithLifecycle()
    val projects by vm.projects.collectAsStateWithLifecycle()
    val matches = allMatches.filter { it.projectId == projectId }
    var editor by rememberSaveable { mutableStateOf<Long?>(null) }
    var moving by remember { mutableStateOf<Chat?>(null) }
    var rename by remember { mutableStateOf<Chat?>(null) }
    var delete by remember { mutableStateOf<Chat?>(null) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.surface).padding(12.dp)) {
        val editing = editor?.let { id ->
            if (id == 0L) app.limen.chat.database.Project(name = "") else projects.find { it.id == id }
        }
        if (editing != null) {
            ProjectEditor(editing, busy, { editor = null }, {
                vm.saveProject(it)
                editor = null
            }, {
                vm.deleteProject(editing.id)
                editor = null
            })
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            ProfileAvatar(avatar, 34)
            Text("Чаты", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = settings, modifier = Modifier.semantics { contentDescription = "Настройки" }) { Sliders() }
        }
        LimenPanel {
            TextField(query, { vm.query.value = it }, Modifier.fillMaxWidth(), placeholder = { Text("Поиск по чатам") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = if (query.isNotBlank()) {
                    { IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Default.Close, "Очистить поиск") } }
                } else null, singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedContainerColor = colors.surfaceContainer, unfocusedContainerColor = colors.surfaceContainer,
                ))
        }
        ProjectBar(vm, projects, projects.find { it.id == projectId }) { editor = it.id }
        if (matches.isEmpty()) {
            Text(
                if (query.isBlank()) "Здесь появятся твои чаты" else "Чаты не найдены",
                Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium,
            )
        }
        val today = java.time.LocalDate.now()
        val zone = java.time.ZoneId.systemDefault()
        val midnight = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val yesterday = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        fun period(chat: Chat) = when {
            chat.pinned -> "Закреплённые"
            chat.updatedAt >= midnight -> "Сегодня"
            chat.updatedAt >= yesterday -> "Вчера"
            else -> "Ранее"
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(matches.size, key = { matches[it].id }) { index ->
                val item = matches[index]
                if (index == 0 || period(matches[index - 1]) != period(item)) {
                    Text(period(item), Modifier.padding(start = 12.dp, top = 14.dp, bottom = 7.dp),
                        style = MaterialTheme.typography.labelLarge, color = colors.primary)
                }
                var menu by remember { mutableStateOf(false) }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (selected == item.id) colors.secondaryContainer else colors.surface,
                    border = if (selected == item.id) BorderStroke(1.dp, colors.primary.copy(alpha = .35f)) else null,
                    modifier = Modifier.fillMaxWidth().animateItem(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.title,
                            Modifier.weight(1f).clickable { openChat(item.id) }.padding(start = 12.dp, top = 14.dp, bottom = 14.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Действия с чатом") }
                            ActionMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(if (item.pinned) "Открепить" else "Закрепить") },
                                    { menu = false; vm.pin(item) },
                                    leadingIcon = { PinIcon() })
                                if (projects.isNotEmpty()) DropdownMenuItem({ Text("Переместить") },
                                    { menu = false; moving = item }, enabled = !busy, leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) })
                                DropdownMenuItem({ Text("Переименовать") }, { menu = false; rename = item },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) })
                                HorizontalDivider(color = colors.outlineVariant)
                                DropdownMenuItem({ Text("Удалить") }, { menu = false; delete = item }, enabled = !busy,
                                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    colors = MenuDefaults.itemColors(textColor = colors.error, leadingIconColor = colors.error))
                            }
                        }
                    }
                }
            }
        }
        LimenPanel(Modifier.padding(top = 12.dp)) {
            Row(Modifier.fillMaxWidth().clickable { vm.query.value = ""; openChat(null); vm.newChat() }
                .padding(start = 20.dp, end = 9.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Новый чат", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Default.Add, null, Modifier.size(40.dp).background(colors.primary, CircleShape).padding(8.dp), tint = colors.onPrimary)
            }
        }
    }
    moving?.let { chat ->
        ProjectList("Переместить чат", projects, { moving = null }) { id ->
            vm.move(chat, id)
            moving = null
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
    projectName: String?,
    showMenu: Boolean,
    onMenu: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onModel: (String) -> Unit,
    choice: String?,
    onMode: (String) -> Unit,
    onStop: () -> Unit,
    onTurn: (Turn, (Long) -> Unit) -> Unit,
    saveMemory: (String, () -> Unit) -> Unit,
    modifier: Modifier,
) {
    val modes = connection.modes[model]
    val mode = modes?.let { choice?.takeIf(it.options::contains) ?: it.default }
    var picker by remember(model, busy, modes) { mutableStateOf<Picker?>(null) }
    var edit by remember { mutableStateOf<Message?>(null) }
    var memory by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Turn?>(null) }
    var draft by rememberSaveable(chat?.id) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val colors = MaterialTheme.colorScheme
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(230)) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (showMenu) IconButton(onClick = onMenu, modifier = Modifier.semantics { contentDescription = "История чатов" }) {
                Canvas(Modifier.size(22.dp)) {
                    val ink = colors.onSurface
                    drawLine(ink, Offset(2.dp.toPx(), 8.dp.toPx()), Offset(20.dp.toPx(), 8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(ink, Offset(2.dp.toPx(), 15.dp.toPx()), Offset(14.dp.toPx(), 15.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                }
            }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                .clickable(enabled = !connection.checking, onClick = if (profile.host.isBlank()) onSettings else onRefresh)
                .heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalArrangement = Arrangement.Center) {
                Text(listOfNotNull(projectName, chat?.title).joinToString(" · ").ifBlank { profile.name }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                ServerStatus(profile, connection)
            }
            IconButton(onClick = onSettings, modifier = Modifier.semantics { contentDescription = "Настройки" }) {
                Sliders()
            }
        }

        Box(Modifier.weight(1f).widthIn(max = 820.dp).fillMaxWidth().graphicsLayer {
            alpha = entrance.value
            translationY = (1f - entrance.value) * 10.dp.toPx()
        }) {
            if (messages.isEmpty()) {
                EmptyChat(profile, connection, onSettings, onRefresh) { draft += it; focus.requestFocus(); keyboard?.show() }
            } else {
                val state = androidx.compose.foundation.lazy.rememberLazyListState()
                val scope = rememberCoroutineScope()
                val showJump by remember(state) {
                    derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 120 }
                }
                LazyColumn(
                    Modifier.fillMaxSize(), state = state, reverseLayout = true,
                    contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 18.dp, bottom = 17.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(messages.asReversed(), key = { it.id }) { message ->
                        MessageItem(
                            message, profile, busy, modifier = Modifier.animateItem(fadeInSpec = tween(230), fadeOutSpec = tween(150)),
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
            ModelPicker(picker, connection, model, mode, { picker = null }, onModel, onMode, onRefresh, onSettings)
        }
        LimenPanel(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 4.dp)) {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
                TextField(
                    draft, { draft = it; picker = null }, Modifier.fillMaxWidth().animateContentSize(tween(170)).focusRequester(focus), maxLines = 5,
                    placeholder = { Text("Напиши сообщение") },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                )
                Row(Modifier.fillMaxWidth().padding(end = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).padding(start = 4.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        ModelControls(model, mode, busy, profile.avatar) {
                            keyboard?.hide()
                            picker = if (picker == it) null else it
                        }
                    }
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
                        modifier = Modifier.size(48.dp),
                    ) {
                        Crossfade(busy, animationSpec = tween(180), label = "Отправка") { generating ->
                            if (generating) Box(
                                Modifier.size(15.dp).background(colors.onPrimary, RoundedCornerShape(3.dp))
                                    .semantics { contentDescription = "Остановить генерацию" },
                            ) else Icon(Icons.AutoMirrored.Filled.ArrowForward, "Отправить", Modifier.size(24.dp).rotate(-90f))
                        }
                    }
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
private fun EmptyChat(profile: Settings, connection: Connection, settings: () -> Unit, refresh: () -> Unit, suggest: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ready = connection.online && connection.models.isNotEmpty()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 27.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        ProfileAvatar(profile.avatar, 118)
        Spacer(Modifier.height(24.dp))
        Text(if (ready) "Что обсудим?" else profile.name, style = MaterialTheme.typography.displaySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        if (ready) {
            val prompts = remember { listOf(
                Triple(Icons.Default.Create, "Помоги написать текст", "Помоги мне написать текст о "),
                Triple(Icons.Default.Info, "Объясни простыми словами", "Объясни простыми словами, как работает "),
                Triple(Icons.AutoMirrored.Filled.List, "Составь план", "Составь пошаговый план для "),
                Triple(Icons.Default.Create, "Улучши мой текст", "Отредактируй текст, сохрани мой тон и объясни главные изменения. Текст — "),
                Triple(Icons.Default.Info, "Найди слабые места идеи", "Разбери мою идею, найди риски и предложи способ её проверить. Идея — "),
                Triple(Icons.AutoMirrored.Filled.List, "Сравни варианты", "Сравни варианты по цене, времени и рискам. Помоги выбрать между "),
                Triple(Icons.Default.Create, "Помоги разобраться в коде", "Объясни, что делает этот код, и найди возможные ошибки. Код — "),
                Triple(Icons.Default.Info, "Проверь мои знания", "Задавай по одному вопросу и разбирай мои ответы по теме "),
                Triple(Icons.AutoMirrored.Filled.List, "Выдели главное", "Составь короткое резюме и выпиши следующие шаги из текста — "),
                Triple(Icons.Default.Create, "Подготовь к разговору", "Помоги сформулировать мысль спокойно и ясно. Мне нужно обсудить "),
                Triple(Icons.Default.Info, "Объясни на примере", "Покажи практический пример и предложи мне упражнение по теме "),
                Triple(Icons.AutoMirrored.Filled.List, "Разбей задачу на шаги", "Предложи первый шаг на 15 минут и составь план для задачи — "),
            ).shuffled().take(3) }
            Column(Modifier.widthIn(max = 360.dp)) {
                prompts.forEachIndexed { index, (icon, label, prompt) ->
                    if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().clickable { suggest(prompt) }.heightIn(min = 60.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, Modifier.size(20.dp), tint = colors.primary)
                        Text(label, Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium)
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(17.dp).rotate(-45f), tint = colors.onSurfaceVariant)
                    }
                }
            }
        } else {
            Text(when {
                profile.host.isBlank() -> "Подключи LM Studio на своём компьютере"
                connection.online -> "Загрузи модель в LM Studio"
                connection.checking -> connection.stage!!.label + "…"
                else -> connection.error ?: "LM Studio пока недоступен"
            }, color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            if (profile.host.isBlank()) Button(onClick = settings) { Text("Подключить сервер") }
            else if (!connection.checking) Button(onClick = refresh) { Text("Повторить") }
        }
    }
}

@Composable
internal fun ServerStatus(profile: Settings, connection: Connection) {
    val colors = MaterialTheme.colorScheme
    val label = when {
        profile.host.isBlank() -> "Сервер не настроен"
        connection.checking -> connection.stage!!.label + "…"
        connection.online -> "Сервер доступен"
        else -> "Нет соединения"
    }
    Row(
        Modifier.padding(vertical = 1.dp),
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
    modifier: Modifier,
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
        Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Surface(
                shape = RoundedCornerShape(topStart = 21.dp, topEnd = 21.dp, bottomStart = 21.dp, bottomEnd = 6.dp),
                color = colors.secondaryContainer, modifier = Modifier.padding(start = 32.dp),
            ) {
                SelectionContainer { Text(item.content, Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) }
            }
            Row {
                IconButton(onClick = onEdit, enabled = !busy) { Icon(Icons.Default.Edit, "Изменить", Modifier.size(18.dp), tint = colors.onSurfaceVariant) }
                IconButton(onClick = onMemory) { Icon(Icons.Default.Add, "В память", Modifier.size(20.dp), tint = colors.onSurfaceVariant) }
            }
        }
        return
    }

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProfileAvatar(profile.avatar, 34)
            Text(profile.name, Modifier.weight(1f).padding(start = 9.dp), fontWeight = FontWeight.SemiBold, fontSize = 19.sp, fontFamily = MaterialTheme.typography.displaySmall.fontFamily)
            if (item.status == "streaming") {
                CircularProgressIndicator(Modifier.size(16.dp).semantics { stateDescription = "Генерация" }, strokeWidth = 2.dp)
                Spacer(Modifier.width(9.dp))
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Действия с ответом") }
                ActionMenu(menu, { menu = false }) {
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
            Text(metrics.joinToString("  ·  "), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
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
