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
        hideSystemBars()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = CinemaPalette.Accent, background = CinemaPalette.Background,
                surface = CinemaPalette.Panel, onSurface = CinemaPalette.Text,
                onSurfaceVariant = CinemaPalette.Muted, outline = CinemaPalette.Border,
            )) {
                val store = remember { ProjectStore(applicationContext) }
                Box(Modifier.fillMaxSize().background(CinemaPalette.Background)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                    DesignCanvas { Studio(store, ::cameraDiagnostics) }
                }
            }
        }
    }

    // Dialogs, pickers and permission prompts bring the bars back; hide them again on return.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun cameraDiagnostics(): List<String> = runCatching {
        val manager = getSystemService(CameraManager::class.java)
        val concurrent=if(android.os.Build.VERSION.SDK_INT>=30)manager.concurrentCameraIds.joinToString {it.joinToString(" + ")} else ""
        val cameraDetails=manager.cameraIdList.map { id ->
            val camera = manager.getCameraCharacteristics(id)
            val fps = camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString() ?: "—"
            val iso = camera.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) ?: "—"
            val exposure = camera.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) ?: "—"
            val torch = camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            uiText(R.string.ui_2473e8209349 ,id,fps,iso,exposure,if (torch) uiText(R.string.ui_747f78e5a0be) else uiText(R.string.ui_dc9337ff5b42))
        }
        cameraDetails+listOf(uiText(R.string.ui_50fe4eeca759)+concurrent.ifBlank {uiText(R.string.ui_9c121997d292)})
    }.getOrElse { listOf(uiText(R.string.ui_c29baff21156 ,it.message.orEmpty())) }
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
    var editorMode by rememberSaveable { mutableStateOf(EditorMode.MONTAGE) }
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
                val voices=store.recoverPcm()
                store.recoverTakes().description()+(if(voices>0)uiText(R.string.ui_c548a3dcc6f4 ,voices) else "")+if(exports>0)uiText(R.string.ui_c10cac02400a ,exports) else ""
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            uiText(R.string.ui_5769cf36ac54)
        }
        if (message.isNotEmpty()) notices.showSnackbar(message)
    }
    fun openCamera(cursor: Long? = null, track: String? = null) {
        cameraCursor = cursor
        cameraTrack = track
        section = StudioSection.Camera
    }
    val project = projects.firstOrNull { it.id == projectId }
    val activity=androidx.activity.compose.LocalActivity.current
    val projectSettings=remember(projectId){projectId?.let {StudioSettings.prefs(store.context,it)}}
    var portraitCapture by remember(projectId){mutableStateOf(projectSettings?.getBoolean("capture_portrait",false)==true)}
    DisposableEffect(projectSettings) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener {prefs,key->
            if(key=="capture_portrait")portraitCapture=prefs.getBoolean("capture_portrait",false)
        }
        projectSettings?.registerOnSharedPreferenceChangeListener(listener)
        onDispose {projectSettings?.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    LaunchedEffect(section,portraitCapture) {
        val orientation=if(section==StudioSection.Camera && portraitCapture)android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if(activity?.requestedOrientation!=orientation)activity?.requestedOrientation=orientation
    }
    fun openProject(id: String) {
        projectId = id
        mediaId = null
        editorMediaId = null
        fromCapture = false
    }
    BackHandler(section != StudioSection.Projects) {
        if (!exportBusy && !cameraBusy) section = StudioSection.Projects
    }

    Column(Modifier.fillMaxSize().background(CinemaPalette.Background)) {
        CinemaTopBar(section, navigationEnabled = !exportBusy && !cameraBusy && !openingControl) {
            if (it != StudioSection.Editor) editorMediaId = null
            if (it == StudioSection.Camera && section != it) openCamera() else section = it
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(if (section == StudioSection.Camera) 0.dp else 8.dp)) {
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
                                editorMode = EditorMode.MONTAGE
                                section = StudioSection.Editor
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                controlError = error.localizedMessage ?: uiText(R.string.ui_e3f7ac84467d)
                            } finally {
                                openingControl = false
                            }
                        }
                    },
                    onSelect = { openProject(it.id) },
                    onDelete = { doomed ->
                        scope.launch {
                            val result = runCatching { withContext(Dispatchers.IO) { store.deleteProject(doomed.id) } }
                            projects = store.projects()
                            if (projectId == doomed.id) projects.firstOrNull()?.id.let { next ->
                                projectId = next; mediaId = null; editorMediaId = null; fromCapture = false
                            }
                            StudioSection.entries.forEach { viewState.removeState("${doomed.id}:${it.name}") }
                            result.onFailure { notices.showSnackbar(it.message ?: uiText(R.string.project_delete_failed)) }
                        }
                    },
                    onCamera = { openCamera() },
                    onEditor = { section = StudioSection.Editor },
                    onMedia = { section = StudioSection.Media },
                )
                project == null -> WorkspaceEmpty(uiText(R.string.ui_b9e300fdac89), uiText(R.string.ui_5029f02d0a94)) {
                    section = StudioSection.Projects
                }
                else -> viewState.SaveableStateProvider("${project.id}:${section.name}") {
                    when (section) {
                        StudioSection.Camera -> CameraScreen(store, project, cameraCursor, cameraTrack,
                            onLighting = { section = StudioSection.Lighting }, onEditor = { take ->
                            editorMode = EditorMode.MONTAGE
                            editorMediaId = take
                            fromCapture = take != null
                            section = StudioSection.Editor
                        }, onBusy = { cameraBusy = it })
                        StudioSection.Editor -> {
                            val switcher: @Composable () -> Unit = { EditorModeSwitch(editorMode) { editorMode = it } }
                            when (editorMode) {
                                EditorMode.MONTAGE -> EditorScreen(store, project, editorMediaId, fromCapture,
                                    onCamera = { cursor, track -> openCamera(cursor, track) },
                                    onMedia = { section = StudioSection.Media }, switcher = switcher,
                                    onFilter = { clip ->
                                        StudioSettings.prefs(store.context, project.id).edit().putString("color_clip", clip).apply()
                                        editorMode = EditorMode.COLOR
                                    })
                                EditorMode.SOUND -> SoundScreen(store, project, switcher)
                                EditorMode.COLOR -> LaboratoryScreen(store, project, switcher)
                            }
                        }
                        StudioSection.Lighting -> LightingScreen(project) { section = StudioSection.Camera }
                        StudioSection.Export -> ExportScreen(store, project) { exportBusy = it }
                        StudioSection.Media -> MediaScreen(store, project, mediaId,
                            onSelect = { mediaId = it },
                            onEditor = { sourceId ->
                                editorMode = EditorMode.MONTAGE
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
    val context=androidx.compose.ui.platform.LocalContext.current
    var cacheMessage by remember {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    var aiSetup by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading(uiText(R.string.ui_62b16130d93a), cameras.size.toString())
            cameras.forEach {
                SheetSection(it.substringBefore('\n')) {
                    val details = it.substringAfter('\n', "")
                    if (details.isNotEmpty()) WorkspaceText(details.replace("  ·  ", "\n"), color = CinemaPalette.Text)
                }
            }
        }
        WorkspacePanel(Modifier.weight(.55f).fillMaxHeight()) {
            WorkspaceHeading(uiText(R.string.ui_0d1c5b940e25))
            WorkspaceText("Cinema Studio Pro")
            WorkspaceText(uiText(R.string.ui_3b496d5a3140))
            WorkspaceDivider()
            WorkspaceAction(uiText(R.string.report_title), Modifier.fillMaxWidth(), icon = "camera", active = true) { reportOpen = true }
            WorkspaceAction(uiText(R.string.ai_connection), Modifier.fillMaxWidth(), icon = "settings") { aiSetup = true }
            WorkspaceAction(uiText(R.string.ui_8ac26090a459),Modifier.fillMaxWidth()){
                scope.launch {
                    val bytes=withContext(Dispatchers.IO){
                        listOf("media-cache","proxies").sumOf {name->
                            val folder=java.io.File(context.cacheDir,name)
                            val size=if(folder.isDirectory)folder.walkTopDown().filter {it.isFile}.sumOf {it.length()} else 0L
                            folder.deleteRecursively();size
                        }
                    }
                    cacheMessage=uiText(R.string.ui_c020671350b4 ,bytes/1024/1024)
                }
            }
            if(cacheMessage.isNotEmpty())WorkspaceText(cacheMessage)
        }
    }
    if (aiSetup) AiConnectionDrawer { aiSetup = false }
    if (reportOpen) DeviceReportDrawer { reportOpen = false }
    }
}
