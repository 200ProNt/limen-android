package app.limen.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class Picker { Models, Reasoning }

private fun label(option: String) = when (option) {
    "off" -> "Выкл"
    "on" -> "Вкл"
    else -> option.replaceFirstChar { it.uppercase() }
}

@Composable
internal fun RowScope.ModelControls(model: String, mode: String?, busy: Boolean, avatar: String, toggle: (Picker) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    TextButton(onClick = { toggle(Picker.Models) }, enabled = !busy, shape = shape,
        modifier = Modifier.weight(1f, fill = false).semantics { contentDescription = "Выбор модели" },
        colors = ButtonDefaults.textButtonColors(containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurface)) {
        Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(18.dp), tint = colors.primary)
        Spacer(Modifier.width(6.dp))
        Text(model.ifBlank { "Модель" }, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
    }
    AnimatedVisibility(mode != null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
        TextButton(onClick = { toggle(Picker.Reasoning) }, enabled = !busy,
            modifier = Modifier.padding(start = 5.dp).semantics { contentDescription = "Рассуждения" },
            colors = ButtonDefaults.textButtonColors(containerColor = if (mode == "off") colors.surfaceContainerHigh else colors.primaryContainer,
                contentColor = if (mode == "off") colors.onSurfaceVariant else colors.onPrimaryContainer)) {
            ProfileAvatar(avatar, 18)
            Spacer(Modifier.width(5.dp))
            Text(label(mode.orEmpty()), maxLines = 1)
        }
    }
}

@Composable
internal fun BoxScope.ModelPicker(
    picker: Picker?, connection: Connection, model: String, mode: String?,
    close: () -> Unit, select: (String) -> Unit, choose: (String) -> Unit,
    refresh: () -> Unit, settings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    BackHandler(picker != null) { close() }
    var last by remember { mutableStateOf(Picker.Models) }
    SideEffect { if (picker != null) last = picker }
    AnimatedVisibility(picker != null, enter = fadeIn(tween(190)), exit = fadeOut(tween(160))) {
        Box(Modifier.fillMaxSize().background(colors.background.copy(alpha = .7f))
            .clickable(interactionSource = null, indication = null, onClickLabel = "Закрыть", onClick = close))
    }
    AnimatedVisibility(picker != null, modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 6.dp),
        enter = fadeIn(tween(200)) + slideInVertically(tween(270)) { it / 6 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(170)) { it / 8 }) {
        LimenPanel(Modifier.animateContentSize(tween(230))) {
            val models = (picker ?: last) == Picker.Models
            val modes = connection.modes[model]
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (models) "Модели" else "Рассуждения", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (models) IconButton(onClick = refresh, enabled = !connection.checking) { Icon(Icons.Default.Refresh, "Обновить список") }
                IconButton(onClick = close) { Icon(Icons.Default.Close, "Закрыть выбор") }
            }
            if (models && connection.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (models && connection.models.isEmpty()) TextButton({ close(); settings() }) {
                Text(if (connection.online) "Нет доступных моделей" else "Подключить LM Studio")
            }
            LazyColumn(Modifier.heightIn(max = 336.dp).padding(horizontal = 8.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                items(if (models) connection.models else modes?.options.orEmpty(), key = { it }) { id ->
                    val active = id == if (models) model else mode
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(if (active) colors.secondaryContainer else colors.surfaceContainer)
                        .semantics { selected = active }
                        .clickable { if (models) select(id) else choose(id); close() }
                        .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (models) id else label(id), style = MaterialTheme.typography.bodyLarge)
                            if (!models && modes?.default == id) Text("По умолчанию в LM Studio", color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (active) Icon(Icons.Default.Check, null, tint = colors.primary)
                    }
                }
            }
        }
    }
}
