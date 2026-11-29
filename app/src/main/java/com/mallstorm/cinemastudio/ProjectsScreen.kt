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
            WorkspaceHeading(uiText(R.string.ui_5029f02d0a94), projects.size.toString())
            WorkspaceDivider()
            WorkspaceAction(
                if (openingControl) uiText(R.string.ui_eb45dc8969d9) else uiText(R.string.ui_51978105882e),
                Modifier.fillMaxWidth(), icon = "film", enabled = !openingControl, onClick = onControl,
            )
            if (controlError.isNotEmpty()) WorkspaceText(controlError, color = CinemaPalette.Danger)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (projects.isEmpty()) item { WorkspaceText(uiText(R.string.ui_d55f5e239e8b)) }
                items(projects, key = { it.id }) { project ->
                    WorkspaceAction("${project.name}  ·  ${project.mode}", Modifier.fillMaxWidth(),
                        icon = "folder", active = project.id == selected?.id) { onSelect(project) }
                }
            }
            if (selected != null) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                WorkspaceAction(uiText(R.string.ui_d4b51f7a04de), icon = "camera", active = true, onClick = onCamera)
                WorkspaceAction(uiText(R.string.ui_7907196aa156), icon = "split", onClick = onEditor)
                WorkspaceAction(uiText(R.string.ui_2a7fbe458460),icon="settings"){settings=true}
                WorkspaceAction(uiText(R.string.ui_0a20ddc9928f), icon = "film", onClick = onMedia)
            }
        }
        WorkspacePanel(Modifier.weight(.65f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading(uiText(R.string.ui_15d568b010da))
            WorkspaceField(name, uiText(R.string.ui_0918b4ba9268), { name = it }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("Фильм", "Шоу").forEach { choice ->
                    WorkspaceAction(projectModeLabel(choice), Modifier.weight(1f), active = choice == mode) { mode = choice }
                }
            }
            WorkspaceAction(uiText(R.string.ui_49ed84ac6492), Modifier.fillMaxWidth(), icon = "plus",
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
            WorkspaceHeading(uiText(R.string.ui_0a20ddc9928f), media.size.toString())
            WorkspaceText(project.name)
            WorkspaceDivider()
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (media.isEmpty()) item { WorkspaceText(uiText(R.string.ui_ae2b01b80aaf)) }
                items(media.size, key = { media[it].id }) { index ->
                    val take = media[index]
                    val kind = sourceKind(take.path)
                    WorkspaceAction(
                        "${if (kind == "audio") uiText(R.string.ui_1718e90d59c5) else if (kind == "graphic") uiText(R.string.ui_7a72a766f2d7) else uiText(R.string.ui_f92fafb4c00a)} ${media.size - index} · ${cinemaTimeUs(take.durationUs)}",
                        Modifier.fillMaxWidth(), icon = if (kind == "audio") "audio" else if (kind == "graphic") "grid" else "film",
                        active = take.id == selected?.id,
                    ) { onSelect(take.id) }
                }
            }
            WorkspaceAction(uiText(R.string.ui_47795a63dbf7), Modifier.fillMaxWidth(), icon = "camera", active = true, onClick = onCamera)
        }
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
            if (selected != null) {
                var info by remember(selected.id){mutableStateOf(store.takeInfo(selected.id))}
                WorkspaceText(uiText(R.string.ui_b2f34a1f7c43 ,info.number)+store.scenes(project.id).firstOrNull {it.id==info.scene}?.let {" · ${it.name}"}.orEmpty())
                WorkspaceAction(if(info.good)uiText(R.string.ui_5e4cd8541b55) else uiText(R.string.ui_0f20b56c1928),active=info.good){
                    info=info.copy(good=!info.good);store.saveTakeInfo(selected.id,info)
                }
                if(info.metadata!="{}") WorkspaceText(info.metadata)
                val linked = selected.id in inTimeline
                WorkspaceHeading(uiText(R.string.ui_0b5267f774e0), if (linked) uiText(R.string.ui_5c562a705fcb) else uiText(R.string.ui_6c211c4335f0))
                ClipMonitor(MonitorSource(selected.path), Modifier.weight(1f).fillMaxWidth(),
                    audioOnly = sourceKind(selected.path) == "audio", imageOnly = sourceKind(selected.path) == "graphic")
                if (linked) WorkspaceAction(uiText(R.string.ui_2e5a44f3ea8f), icon = "split") { onEditor(selected.id) }
            } else WorkspaceEmpty(uiText(R.string.ui_4642ab676eff))
        }
    }
}


private fun sourceKind(path: String) = when (path.substringAfterLast('.').lowercase()) {
    "audio", "wav", "m4a" -> "audio"
    "png", "jpg", "jpeg" -> "graphic"
    else -> "video"
}
