package app.limen.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.limen.chat.database.Project

@Composable
internal fun PinIcon() {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(23.dp).rotate(35f)) {
        val u = size.width / 24
        val head = Path().apply {
            moveTo(6*u, 3*u); lineTo(18*u, 3*u); lineTo(16*u, 6*u)
            lineTo(16*u, 11*u); lineTo(20*u, 15*u); lineTo(4*u, 15*u)
            lineTo(8*u, 11*u); lineTo(8*u, 6*u); close()
        }
        drawPath(head, ink)
        drawLine(ink, Offset(12*u, 14*u), Offset(12*u, 22*u), 1.8f*u, StrokeCap.Round)
    }
}

@Composable
internal fun ProjectBar(vm: ChatViewModel, projects: List<Project>, current: Project?, edit: (Project) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ choosing = true }, Modifier.weight(1f).semantics { contentDescription = "Выбор проекта" }) {
            Text(current?.name ?: "Без проекта", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.KeyboardArrowDown, null)
        }
        if (current != null) IconButton({ edit(current) }) { Icon(Icons.Default.Edit, "Настройки проекта") }
        IconButton({ edit(Project(name = "")) }) { Icon(Icons.Default.Add, "Создать проект") }
    }
    if (choosing) ProjectList("Проекты", projects, { choosing = false }) {
        choosing = false
        vm.openProject(it)
    }
}

@Composable
internal fun ProjectList(title: String, projects: List<Project>, dismiss: () -> Unit, select: (Long?) -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Без проекта", Modifier.fillMaxWidth().clickable { select(null) }.padding(vertical = 16.dp))
            projects.forEach {
                HorizontalDivider()
                Text(it.name, Modifier.fillMaxWidth().clickable { select(it.id) }.padding(vertical = 16.dp))
            }
        }
    }, confirmButton = { TextButton(dismiss) { Text("Закрыть") } })
}

@Composable
internal fun ProjectEditor(project: Project, busy: Boolean, dismiss: () -> Unit, save: (Project) -> Unit, delete: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(project.name) }
    var instructions by rememberSaveable { mutableStateOf(project.instructions) }
    var share by rememberSaveable { mutableStateOf(project.shareHistory) }
    var confirm by remember { mutableStateOf(false) }
    BackHandler { dismiss() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (project.id == 0L) "Новый проект" else "Настройки проекта", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(name, { name = it.take(64) }, Modifier.fillMaxWidth(), label = { Text("Название проекта") },
            singleLine = true, shape = RoundedCornerShape(18.dp))
        OutlinedTextField(instructions, { instructions = it.take(12000) }, Modifier.fillMaxWidth(), label = { Text("Инструкции проекта") },
            minLines = 3, maxLines = 7, shape = RoundedCornerShape(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Учитывать другие чаты проекта", Modifier.weight(1f))
            Switch(share, { share = it })
        }
        Text("В проекте своя память. С ней можно работать в настройках ассистента.", style = MaterialTheme.typography.bodySmall)
        if (project.id != 0L) TextButton({ confirm = true }, enabled = !busy) {
            Text("Удалить проект", color = MaterialTheme.colorScheme.error)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(dismiss) { Text("Отмена") }
            TextButton({ save(project.copy(name = name.trim(), instructions = instructions.trim(), shareHistory = share)) },
                enabled = name.isNotBlank()) { Text(if (project.id == 0L) "Создать" else "Сохранить") }
        }
    }
    if (confirm) Confirm("Удалить проект?", "Чаты перейдут в раздел «Без проекта». Инструкции и память проекта будут удалены.",
        { confirm = false }, confirm = delete)
}
