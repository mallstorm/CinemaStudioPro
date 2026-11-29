package com.mallstorm.cinemastudio

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = CinemaPalette.Accent, background = CinemaPalette.Background,
                surface = CinemaPalette.Panel, onSurface = CinemaPalette.Text,
                onSurfaceVariant = CinemaPalette.Muted, outline = CinemaPalette.Border,
            )) {
                Studio(remember { ProjectStore(applicationContext) }, ::cameraDiagnostics)
            }
        }
    }

    private fun cameraDiagnostics(): List<String> = runCatching {
        val manager = getSystemService(CameraManager::class.java)
        manager.cameraIdList.map { id ->
            val camera = manager.getCameraCharacteristics(id)
            val fps = camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString() ?: "—"
            val iso = camera.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) ?: "—"
            val exposure = camera.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) ?: "—"
            val torch = camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            "Камера $id\nFPS $fps\nISO $iso  ·  Выдержка $exposure нс  ·  Подсветка ${if (torch) "есть" else "нет"}"
        }
    }.getOrElse { listOf("Диагностика недоступна. ${it.message.orEmpty()}") }
}

@Composable
private fun Studio(store: ProjectStore, readDiagnostics: () -> List<String>) {
    val viewState = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    var openingControl by remember { mutableStateOf(false) }
    var controlError by remember { mutableStateOf("") }
    var section by rememberSaveable { mutableStateOf(StudioSection.Projects) }
    var projects by remember { mutableStateOf(store.projects()) }
    val workspace=remember {store.context.getSharedPreferences("workspace",android.content.Context.MODE_PRIVATE)}
    var projectId by rememberSaveable {mutableStateOf(workspace.getString("project",null)?.takeIf {id->projects.any {it.id==id}} ?: projects.firstOrNull()?.id)}
    LaunchedEffect(projectId){workspace.edit().putString("project",projectId).apply()}
    var cameraBusy by remember { mutableStateOf(false) }
    var exportBusy by remember { mutableStateOf(false) }
    var mediaId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorMediaId by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraCursor by rememberSaveable { mutableStateOf<Long?>(null) }
    var cameraTrack by rememberSaveable { mutableStateOf<String?>(null) }
    var fromCapture by rememberSaveable { mutableStateOf(false) }
    val notices = remember { SnackbarHostState() }
    LaunchedEffect(store) {
        val message = try {
            withContext(Dispatchers.IO) {
                val exports=store.recoverExportJobs()
                store.recoverTakes().description()+if(exports>0)"\nПрерванных экспортов: $exports. Временные файлы очищены" else ""
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Не удалось проверить незавершённые записи"
        }
        if (message.isNotEmpty()) notices.showSnackbar(message)
    }
    fun openCamera(cursor: Long? = null, track: String? = null) {
        cameraCursor = cursor
        cameraTrack = track
        section = StudioSection.Camera
    }
    val project = projects.firstOrNull { it.id == projectId }
    fun openProject(id: String) {
        projectId = id
        mediaId = null
        editorMediaId = null
        fromCapture = false
    }
    BackHandler(section != StudioSection.Projects) {
        if (!exportBusy && !cameraBusy) section = StudioSection.Projects
    }

    Column(Modifier.fillMaxSize().background(CinemaPalette.Background)
        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        CinemaTopBar(section, navigationEnabled = !exportBusy && !cameraBusy && !openingControl) {
            if (it != StudioSection.Editor) editorMediaId = null
            if (it == StudioSection.Camera && section != it) openCamera() else section = it
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(if (section == StudioSection.Camera) 0.dp else 7.dp)) {
            when {
                section == StudioSection.Settings -> SettingsScreen(readDiagnostics)
                section == StudioSection.Projects -> ProjectsScreen(
                    store=store,onChanged={projects=store.projects()},
                    projects = projects, selected = project,
                    onCreate = { name, mode ->
                        val created = store.create(name, mode)
                        projects = store.projects()
                        openProject(created.id)
                        openCamera()
                    },
                    openingControl = openingControl, controlError = controlError,
                    onControl = {
                        openingControl = true
                        controlError = ""
                        scope.launch {
                            try {
                                val sample = withContext(Dispatchers.IO) { store.openControlProject() }
                                projects = store.projects()
                                openProject(sample.id)
                                section = StudioSection.Editor
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                controlError = error.localizedMessage ?: "Не удалось открыть контрольный проект"
                            } finally {
                                openingControl = false
                            }
                        }
                    },
                    onSelect = { openProject(it.id) },
                    onCamera = { openCamera() },
                    onEditor = { section = StudioSection.Editor },
                    onMedia = { section = StudioSection.Media },
                )
                project == null -> WorkspaceEmpty("Сначала создайте проект", "Проекты") {
                    section = StudioSection.Projects
                }
                else -> viewState.SaveableStateProvider("${project.id}:${section.name}") {
                    when (section) {
                        StudioSection.Camera -> CameraScreen(store, project, cameraCursor, cameraTrack, onEditor = { take ->
                            editorMediaId = take
                            fromCapture = take != null
                            section = StudioSection.Editor
                        }, onBusy = { cameraBusy = it })
                        StudioSection.Editor -> EditorScreen(store, project, editorMediaId, fromCapture,
                            onCamera = { cursor, track -> openCamera(cursor, track) },
                            onMedia = { section = StudioSection.Media })
                        StudioSection.Sound -> SoundScreen(store, project)
                        StudioSection.Laboratory -> LaboratoryScreen(store, project)
                        StudioSection.Lighting -> LightingScreen(project)
                        StudioSection.Export -> ExportScreen(store, project) { exportBusy = it }
                        StudioSection.Media -> MediaScreen(store, project, mediaId,
                            onSelect = { mediaId = it },
                            onEditor = { sourceId ->
                                editorMediaId = sourceId
                                fromCapture = false
                                section = StudioSection.Editor
                            },
                            onCamera = { openCamera() })
                        else -> Unit
                    }
                }
            }
            SnackbarHost(notices, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun SettingsScreen(readDiagnostics: () -> List<String>) {
    val cameras = remember { readDiagnostics() }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading("Диагностика камер", cameras.size.toString())
            cameras.forEach {
                WorkspaceDivider()
                WorkspaceText(it, color = CinemaPalette.Text)
            }
        }
        WorkspacePanel(Modifier.weight(.55f).fillMaxHeight()) {
            WorkspaceHeading("О студии")
            WorkspaceText("Cinema Studio Pro")
            WorkspaceText("Проекты и медиа хранятся на устройстве.")
            WorkspaceDivider()
            WorkspaceText("Cinema 3D · движок ещё не подключён")
        }
    }
}
