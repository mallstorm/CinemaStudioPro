package com.mallstorm.cinemastudio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ProjectsScreen(
    store:ProjectStore, onChanged:()->Unit,
    projects: List<Project>,
    selected: Project?,
    onCreate: (String, String) -> Unit,
    openingControl: Boolean,
    controlError: String,
    onControl: () -> Unit,
    onSelect: (Project) -> Unit,
    onCamera: () -> Unit,
    onEditor: () -> Unit,
    onMedia: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf("Фильм") }
    var settings by remember {mutableStateOf(false)}
    if(settings && selected!=null) ProjectSettingsDialog(store,selected,{settings=false},onChanged)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
            WorkspaceHeading("Проекты", projects.size.toString())
            WorkspaceDivider()
            WorkspaceAction(
                if (openingControl) "Подготовка проекта…" else "Контрольный проект · 4 видео",
                Modifier.fillMaxWidth(), icon = "film", enabled = !openingControl, onClick = onControl,
            )
            if (controlError.isNotEmpty()) WorkspaceText(controlError, color = CinemaPalette.Danger)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (projects.isEmpty()) item { WorkspaceText("Создайте первый проект") }
                items(projects, key = { it.id }) { project ->
                    WorkspaceAction("${project.name}  ·  ${project.mode}", Modifier.fillMaxWidth(),
                        icon = "folder", active = project.id == selected?.id) { onSelect(project) }
                }
            }
            if (selected != null) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                WorkspaceAction("Снять", icon = "camera", active = true, onClick = onCamera)
                WorkspaceAction("Монтаж", icon = "split", onClick = onEditor)
                WorkspaceAction("Сцены",icon="settings"){settings=true}
                WorkspaceAction("Медиатека", icon = "film", onClick = onMedia)
            }
        }
        WorkspacePanel(Modifier.weight(.65f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading("Новый проект")
            WorkspaceField(name, "Название", { name = it }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("Фильм", "Шоу").forEach { choice ->
                    WorkspaceAction(choice, Modifier.weight(1f), active = choice == mode) { mode = choice }
                }
            }
            WorkspaceAction("Создать проект", Modifier.fillMaxWidth(), icon = "plus",
                active = true, enabled = !openingControl && name.isNotBlank()) {
                onCreate(name, mode)
                name = ""
            }
        }
    }
}

@Composable
internal fun MediaScreen(
    store: ProjectStore,
    project: Project,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onEditor: (String) -> Unit,
    onCamera: () -> Unit,
) {
    val media = remember(project.id) { store.takes(project.id) }
    val selected = media.firstOrNull { it.id == selectedId } ?: media.firstOrNull()
    val inTimeline = remember(project.id) { store.timeline(project.id).map { it.source }.toSet() }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspacePanel(Modifier.weight(.55f).fillMaxHeight()) {
            WorkspaceHeading("Медиатека", media.size.toString())
            WorkspaceText(project.name)
            WorkspaceDivider()
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (media.isEmpty()) item { WorkspaceText("Здесь появятся снятые и импортированные материалы") }
                items(media.size, key = { media[it].id }) { index ->
                    val take = media[index]
                    val kind = sourceKind(take.path)
                    WorkspaceAction(
                        "${if (kind == "audio") "Аудио" else if (kind == "graphic") "Титр" else "Видео"} ${media.size - index} · ${cinemaTimeUs(take.durationUs)}",
                        Modifier.fillMaxWidth(), icon = if (kind == "audio") "audio" else if (kind == "graphic") "grid" else "film",
                        active = take.id == selected?.id,
                    ) { onSelect(take.id) }
                }
            }
            WorkspaceAction("Снять дубль", Modifier.fillMaxWidth(), icon = "camera", active = true, onClick = onCamera)
        }
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
            if (selected != null) {
                var info by remember(selected.id){mutableStateOf(store.takeInfo(selected.id))}
                WorkspaceText("Дубль ${info.number}"+store.scenes(project.id).firstOrNull {it.id==info.scene}?.let {" · ${it.name}"}.orEmpty())
                WorkspaceAction(if(info.good)"★ Удачный дубль" else "☆ Пометить удачным",active=info.good){
                    info=info.copy(good=!info.good);store.saveTakeInfo(selected.id,info)
                }
                if(info.metadata!="{}") WorkspaceText(info.metadata)
                val linked = selected.id in inTimeline
                WorkspaceHeading("Исходник", if (linked) "На шкале" else "В медиатеке")
                ClipMonitor(MonitorSource(selected.path), Modifier.weight(1f).fillMaxWidth(),
                    audioOnly = sourceKind(selected.path) == "audio", imageOnly = sourceKind(selected.path) == "graphic")
                if (linked) WorkspaceAction("Показать на шкале", icon = "split") { onEditor(selected.id) }
            } else WorkspaceEmpty("В проекте пока нет материалов")
        }
    }
}


private fun sourceKind(path: String) = when (path.substringAfterLast('.').lowercase()) {
    "audio", "wav", "m4a" -> "audio"
    "png", "jpg", "jpeg" -> "graphic"
    else -> "video"
}
