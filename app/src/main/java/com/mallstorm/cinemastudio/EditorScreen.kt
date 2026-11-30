@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.mallstorm.cinemastudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun EditorScreen(
    store: ProjectStore,
    project: Project,
    sourceId: String?,
    fromCapture: Boolean,
    onCamera: (Long, String?) -> Unit,
    onMedia: () -> Unit,
    switcher: @Composable () -> Unit,
    onFilter: (String) -> Unit,
) {
    var clips by remember { mutableStateOf(store.timeline(project.id)) }
    var tracks by remember { mutableStateOf(store.tracks(project.id)) }
    val initialClip = remember(sourceId) {
        clips.firstOrNull { it.id == sourceId } ?: clips.firstOrNull { it.source == sourceId }
    }
    var selected by rememberSaveable { mutableStateOf(initialClip?.id) }
    val workspace=remember(project.id){StudioSettings.prefs(store.context,project.id)}
    var cursor by rememberSaveable {mutableLongStateOf(initialClip?.start ?: workspace.getLong("cursor",0L))}
    LaunchedEffect(cursor){kotlinx.coroutines.delay(350);workspace.edit().putLong("cursor",cursor).apply()}
    var parameterVersion by remember {mutableIntStateOf(0)}
    DisposableEffect(workspace) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener {_,key->
            if(key?.startsWith("lut_")==true || CLIP_PARAMETER_DEFAULTS.keys.any {key?.startsWith(it+"_")==true}) parameterVersion++
        }
        workspace.registerOnSharedPreferenceChangeListener(listener)
        onDispose {workspace.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    var markers by remember {mutableStateOf(store.markers(project.id))}
    var markerDialog by remember {mutableStateOf(false)}
    var editTitle by remember {mutableStateOf<ProjectStore.TimelineClip?>(null)}
    var voiceDialog by remember {mutableStateOf(false)}
    var titleDialog by remember {mutableStateOf(false)}
    var focusCursor by remember {mutableIntStateOf(0)}
    var snapping by remember {mutableStateOf(workspace.getBoolean("snap",true))}

    var seek by remember {
        val selectedClip = clips.firstOrNull { it.id == selected }
        mutableStateOf(selectedClip?.let { MonitorSeek((cursor - it.start).coerceIn(0L, it.duration)) },
            neverEqualPolicy())
    }
    var previewProject by rememberSaveable { mutableStateOf(initialClip == null || fromCapture) }
    var projectSeek by remember { mutableStateOf<MonitorSeek?>(null, neverEqualPolicy()) }
    val composition = remember(tracks, clips) { CompositionPlan.from(tracks, clips) }
    LaunchedEffect(sourceId) {
        if (initialClip != null) {
            selected = initialClip.id
            cursor = initialClip.start
            seek = MonitorSeek(0)
            projectSeek = MonitorSeek(initialClip.start)
            previewProject = fromCapture
        }
    }
    var zoom by rememberSaveable { mutableFloatStateOf(52f) }
    var status by remember { mutableStateOf(if (fromCapture && initialClip != null) uiText(R.string.ui_06279db87f9b) else "") }
    var importing by remember { mutableStateOf(false) }
    var importTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var importDialog by rememberSaveable { mutableStateOf(false) }
    var importKinds by rememberSaveable { mutableStateOf("video") }
    var moreOpen by remember { mutableStateOf(false) }
    var layerOpen by remember { mutableStateOf(false) }
    var soundOpen by remember { mutableStateOf(false) }
    var aiOpen by remember { mutableStateOf(false) }
    var inspectorTab by rememberSaveable { mutableIntStateOf(0) }
    var timelineOpen by rememberSaveable { mutableStateOf(workspace.getBoolean("deck_timeline", true)) }
    var inspector by rememberSaveable { mutableStateOf(false) }
    var trackDialog by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = tracks.firstOrNull { it.id == importTrackId }
        importTrackId = null
        if (uri != null && target != null) {
            importing = true
            scope.launch {
                try {
                    val take = withContext(Dispatchers.IO) { store.importMedia(project.id, uri, target.id, target.kind) }
                    clips = store.timeline(project.id)
                    clips.firstOrNull { it.source == take.id }?.let {
                        selected = it.id
                        cursor = it.start
                        seek = MonitorSeek(0)
                        projectSeek = MonitorSeek(it.start)
                    }
                    status = uiText(R.string.ui_b30e939b6f23)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    status = error.message ?: uiText(R.string.ui_0ac31d6afe0e)
                } finally {
                    importing = false
                }
            }
        }
    }

    val clip = clips.firstOrNull { it.id == selected }
    val track = tracks.firstOrNull { it.id == clip?.track }
    val historyState = remember(clips, tracks,parameterVersion) { store.historyState(project.id) }
    val end = (clips.maxOfOrNull { it.start + it.duration } ?: 0L).coerceAtLeast(1_000_000L)
    fun moveCursor(time: Long) {
        cursor = time.coerceIn(0L, end)
        projectSeek = MonitorSeek(cursor)
        if (clip != null && cursor >= clip.start && cursor < clip.start + clip.duration) {
            seek = MonitorSeek(cursor - clip.start)
        }
    }

    fun reload(message: String) { clips = store.timeline(project.id); status = message }
    fun history(redo: Boolean) {
        runCatching { if (redo) store.redoEdit(project.id) else store.undoEdit(project.id) }.onSuccess { id ->
            selected = id
            reload(uiText(if (redo) R.string.ui_19da41ff2299 else R.string.ui_44826993f618))
            clips.firstOrNull { it.id == id }?.let { moveCursor(it.start) }
        }.onFailure { status = it.message ?: uiText(if (redo) R.string.ui_d04c767e8775 else R.string.ui_203a8338436b) }
    }
    fun split() {
        val current = clip ?: return
        runCatching { store.split(current.id, cursor) }
            .onSuccess { reload(uiText(R.string.ui_0355b5ac11f2)) }
            .onFailure { status = it.message ?: uiText(R.string.ui_198c77f3b4b6) }
    }
    fun join() {
        val current = clip ?: return
        runCatching { store.joinClips(current.id) }
            .onSuccess { selected = it; reload(uiText(R.string.ui_f63643294a04)) }
            .onFailure { status = it.message ?: uiText(R.string.ui_a07d03d528ce) }
    }
    fun unlink() {
        val current = clip ?: return
        runCatching { store.unlinkClip(current.id) }
            .onSuccess { reload(uiText(R.string.ui_5ab1c51c0736)) }
            .onFailure { status = it.message ?: uiText(R.string.ui_db2927bd7140) }
    }
    fun delete() {
        val current = clip ?: return
        runCatching { store.deleteClip(current.id) }
            .onSuccess { selected = null; inspector = false; reload(uiText(R.string.ui_e0cc6f419786)) }
            .onFailure { status = it.message ?: uiText(R.string.ui_da19c8c8cc2d) }
    }
    fun closeGap() {
        runCatching { store.closeGap(project.id, cursor) }.onSuccess {
            cursor = it; clips = store.timeline(project.id); projectSeek = MonitorSeek(cursor)
        }.onFailure { status = it.message ?: uiText(R.string.ui_87262e1a0944) }
    }
    fun importInto(kinds: String) { importKinds = kinds; importDialog = true }

    val editable = clip != null && track?.locked == false
    val titleClip = clip?.takeIf { track?.kind == "graphic" &&
        org.json.JSONObject(store.takeInfo(it.source).metadata).optString("type") == "title" }
    val wheel: @Composable (Modifier) -> Unit = { area ->
        val shoot = { onCamera(cursor, track?.id?.takeIf { track.kind == "video" && !track.locked }) }
        if (clip == null) ActionWheel(
            top = WheelAction("gallery", uiText(R.string.wheel_media), enabled = !importing) { importInto("video") },
            left = WheelAction("tracks", uiText(R.string.wheel_layer), enabled = !importing) { layerOpen = true },
            right = WheelAction("audio", uiText(R.string.wheel_audio), enabled = !importing) { importInto("audio") },
            bottom = WheelAction("mic", uiText(R.string.ui_2a5a360bba66)) { voiceDialog = true },
            centerLabel = uiText(R.string.ui_d4b51f7a04de), onCenter = shoot, modifier = area,
        ) else ActionWheel(
            top = WheelAction("sun", uiText(R.string.wheel_filter), enabled = track?.kind != "audio") { onFilter(clip.id) },
            left = WheelAction("split", uiText(R.string.ui_b34f0e64a208),
                enabled = editable && cursor > clip.start && cursor < clip.start + clip.duration) { split() },
            right = WheelAction("trash", if (fromCapture && clip.id == sourceId) uiText(R.string.hud_remove)
                else uiText(R.string.ui_be99b1361201), enabled = editable, danger = true) { delete() },
            bottom = WheelAction("sliders", uiText(R.string.ui_320af97271a0)) { inspector = !inspector },
            centerLabel = uiText(R.string.ui_d4b51f7a04de), onCenter = shoot, modifier = area,
            onClose = { selected = null; inspector = false; previewProject = true; projectSeek = MonitorSeek(cursor) },
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val state = historyState
            Column(Modifier.width(50.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                EditorTool("undo", uiText(R.string.ui_7c47f7292ba4), description = uiText(R.string.ui_818038df769e),
                    enabled = state.canUndo) { history(false) }
                EditorTool("redo", uiText(R.string.hud_redo), description = uiText(R.string.ui_93db04e2d928),
                    enabled = state.canRedo) { history(true) }
                EditorTool("magnet", uiText(R.string.ui_6c86f9284ec8), active = snapping) {
                    snapping = !snapping; workspace.edit().putBoolean("snap", snapping).apply()
                }
                EditorTool("sliders", uiText(R.string.deck_mixer), description = uiText(R.string.drawer_sound),
                    active = soundOpen) { soundOpen = true }
                EditorTool("more", uiText(R.string.wheel_more), active = moreOpen) { moreOpen = true }
            }
            WorkspacePanel(Modifier.weight(1f).fillMaxHeight(), PaddingValues(6.dp)) {
                val controls: @Composable ColumnScope.() -> Unit = {
                    switcher()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        WorkspaceAction(uiText(R.string.ui_f45edf006851), Modifier.weight(1f), active = previewProject) {
                            projectSeek = MonitorSeek(cursor)
                            previewProject = true
                        }
                        WorkspaceAction(uiText(R.string.ui_0b5267f774e0), Modifier.weight(1f), enabled = clip != null, active = !previewProject) {
                            if (clip != null) seek = MonitorSeek((cursor - clip.start).coerceIn(0L, clip.duration))
                            previewProject = false
                        }
                    }
                    val frameRate=FrameRate(projectFrameRate(workspace,project.mode))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        WorkspaceAction("‹"){moveCursor(frameRate.adjacentFrame(cursor,-1))}
                        WorkspaceAction("›"){moveCursor(frameRate.adjacentFrame(cursor,1))}
                        WorkspaceAction(uiText(R.string.ui_e078a0edfe24), Modifier.weight(1f)){focusCursor++}
                    }
                    WorkspaceValue(cinemaTimeUs(cursor), Modifier.align(Alignment.CenterHorizontally), CinemaPalette.Accent)
                }
                if (previewProject) {
                    ProjectMonitor(project, composition, cursor, projectSeek, Modifier.weight(1f).fillMaxWidth(), controls) {
                        cursor = it.coerceIn(0L, end)
                    }
                } else {
                    ClipMonitor(
                        clip?.let { MonitorSource(it.path, it.offset, it.duration) },
                        Modifier.weight(1f).fillMaxWidth(), seek = seek, audioOnly = track?.kind == "audio",
                        imageOnly = track?.kind == "graphic", side = controls,
                        onPosition = { position -> if (clip != null) cursor = clip.start + position.coerceIn(0L, clip.duration) },
                    )
                }
            }
            wheel(Modifier.align(Alignment.CenterVertically))
            }
            WorkspacePanel(Modifier.height(if (timelineOpen) 166.dp else 36.dp).fillMaxWidth().animateContentSize(),
                PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    DeckHandle(uiText(R.string.ui_bedb38dda9db), timelineOpen, Modifier.weight(1f)) {
                        timelineOpen = !timelineOpen
                        workspace.edit().putBoolean("deck_timeline", timelineOpen).apply()
                    }
                    if (status.isNotEmpty()) {
                        Text(status, Modifier.weight(1f), fontSize = 10.sp, color = CinemaPalette.Muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (timelineOpen) {
                        WorkspaceText(uiText(R.string.ui_e037e967d3d8))
                        CinemaSlider(zoom, 12f, 120f, Modifier.width(78.dp), label = uiText(R.string.ui_85512bb959bb)) { zoom = it }
                    } else CinemaSlider((cursor / 1000f).coerceIn(0f, end / 1000f), 0f, end / 1000f, Modifier.width(520.dp),
                        label = uiText(R.string.deck_scrub)) { moveCursor(it.toLong() * 1000) }
                }
                if (timelineOpen) Timeline(
                    tracks, clips, end, cursor, zoom, selected, Modifier.fillMaxWidth().weight(1f),
                    focusCursor=focusCursor,onZoom={zoom=it},
                    markers=markers,
                    onSeek = ::moveCursor,
                    onClip = {
                        selected = it.id
                        cursor = it.start
                        seek = MonitorSeek(0)
                        projectSeek = MonitorSeek(it.start)
                    },
                    onGesture={item,delta,edge->
                        runCatching {
                            val start=when(edge){1->(item.start+delta).coerceIn((item.start-item.offset).coerceAtLeast(0),item.start+item.duration-1);2->item.start;else->(item.start+delta).coerceAtLeast(0)}
                            val aligned=if(snapping && edge==0)store.snapPlacement(project.id,start,item.duration,cursor,item.id,40_000) else start
                            val shift=start-item.start
                            val offset=if(edge==1)item.offset+shift else item.offset
                            val duration=when(edge){1->item.duration-shift;2->(item.duration+delta).coerceAtLeast(1);else->item.duration}
                            store.editClip(item.id,item.track,if(edge==0)aligned else start,offset,duration,
                                fadeInUs=item.fadeInUs.coerceAtMost(duration),fadeOutUs=item.fadeOutUs.coerceAtMost(duration))
                        }.onSuccess {selected=item.id;clips=store.timeline(project.id);status=uiText(R.string.ui_abea2aa0b729)}
                            .onFailure {status=it.message ?: uiText(R.string.ui_b41c210b8836)}
                    },
                    onLock = { store.lockTrack(it.id, !it.locked); tracks = store.tracks(project.id) },
                )
            }
        }
        if (inspector && clip != null && track != null) {
            key(clip) {
                ClipInspector(store,project,clip, track, tracks, inspectorTab, { inspectorTab = it }, { inspector = false }) { target, start, offset, duration, duplicate, fadeIn, fadeOut ->
                    val aligned=if(snapping) store.snapPlacement(project.id,start,duration,cursor,clip.id,40_000) else start
                    val id = store.editClip(clip.id, target, aligned, offset, duration, duplicate, fadeIn, fadeOut)
                    clips = store.timeline(project.id)
                    selected = id
                    cursor = start
                    seek = MonitorSeek(0)
                    projectSeek = MonitorSeek(start)
                    status = if (duplicate) uiText(R.string.ui_d0a0f4a689d4) else uiText(R.string.ui_abea2aa0b729)
                    inspector = false
                }
            }
        }
        if (layerOpen) StudioDrawer(uiText(R.string.wheel_layer), { layerOpen = false }, width = 260.dp) {
            DrawerChoice("text", uiText(R.string.ui_7a72a766f2d7), uiText(R.string.layer_title_detail)) {
                layerOpen = false; editTitle = null; titleDialog = true
            }
            DrawerChoice("gallery", uiText(R.string.wheel_picture), uiText(R.string.layer_picture_detail)) {
                layerOpen = false; importInto("graphic")
            }
            DrawerChoice("film", uiText(R.string.wheel_video_layer), uiText(R.string.layer_video_detail)) {
                layerOpen = false; importInto("video")
            }
        }
        if (moreOpen) StudioDrawer(uiText(R.string.wheel_more), { moreOpen = false }, side = DrawerSide.LEFT, width = 270.dp) {
            DrawerChoice("flag", uiText(R.string.ui_c8bb583b5ce7)) { moreOpen = false; markerDialog = true }
            DrawerChoice("gap", uiText(R.string.hud_gap)) { moreOpen = false; closeGap() }
            DrawerChoice("tracks", uiText(R.string.ui_7412f69c2d72)) { moreOpen = false; trackDialog = true }
            DrawerChoice("gallery", uiText(R.string.ui_2f2bfeb36e93)) { moreOpen = false; onMedia() }
            DrawerChoice("join", uiText(R.string.ui_a012df658774), enabled = editable) { moreOpen = false; join() }
            if (titleClip != null) DrawerChoice("text", uiText(R.string.ui_8248a2b89300)) {
                moreOpen = false; editTitle = titleClip; titleDialog = true
            }
            if (clip?.linkGroup != null) DrawerChoice("unlink", uiText(R.string.hud_unlink), enabled = editable) {
                moreOpen = false; unlink()
            }
            DrawerChoice("sliders", uiText(R.string.ai_writer), uiText(R.string.ai_writer_detail)) {
                moreOpen = false; aiOpen = true
            }
        }
        if (soundOpen) SoundDrawer(store, project) { soundOpen = false }
        if (aiOpen) AiWriterDrawer(project) { aiOpen = false }
        if (importDialog) StudioDrawer(uiText(R.string.ui_c0a4d7d11749), { importDialog = false }, width = 280.dp) {
            val destinations = tracks.filter { !it.locked && it.kind in importKinds.split(",") }
            if (destinations.isEmpty()) WorkspaceText(uiText(R.string.ui_1c06c33b61e3))
            destinations.forEach { track ->
                DrawerChoice(when (track.kind) { "audio" -> "audio"; "graphic" -> "gallery"; else -> "film" }, track.name) {
                    importTrackId = track.id
                    importDialog = false
                    picker.launch(if (track.kind == "graphic") arrayOf("image/png", "image/jpeg") else arrayOf("${track.kind}/*"))
                }
            }
        }
        if (markerDialog) MarkerDialog(store,project,cursor,{markerDialog=false},{cursor=it;projectSeek=MonitorSeek(it)},{markers=store.markers(project.id)})
        if (voiceDialog) VoiceoverDialog(store,project,cursor,{voiceDialog=false}) {id->
            voiceDialog=false;clips=store.timeline(project.id);tracks=store.tracks(project.id);selected=id;status=uiText(R.string.ui_eefcaca01974)
        }
        if (titleDialog) TitleDialog(store,project,cursor,editTitle,{titleDialog=false}) {id->
            titleDialog=false;clips=store.timeline(project.id);tracks=store.tracks(project.id);selected=id;status=uiText(R.string.ui_4a9eb0a3ed76)
        }
        if (trackDialog) TrackDialog(store, project, tracks, onDismiss = { trackDialog = false }) {
            tracks = store.tracks(project.id)
        }
    }
}

@Composable
private fun Timeline(
    tracks: List<ProjectStore.Track>,
    clips: List<ProjectStore.TimelineClip>,
    end: Long,
    cursor: Long,
    zoom: Float,
    selected: String?,
    modifier: Modifier,
    onSeek: (Long) -> Unit,
    onClip: (ProjectStore.TimelineClip) -> Unit,
    onLock: (ProjectStore.Track) -> Unit,
    focusCursor:Int,
    onZoom:(Float)->Unit,
    markers:List<StudioMarker>,
    onGesture:(ProjectStore.TimelineClip,Long,Int)->Unit,
) {
    val latestZoom by rememberUpdatedState(zoom)
    val zoomCallback by rememberUpdatedState(onZoom)
    val height = 27.dp
    val latestSeek by rememberUpdatedState(onSeek)
    val grouped = remember(clips) { clips.groupBy { it.track } }
    BoxWithConstraints(modifier.pointerInput(Unit){
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed=false)
            do {
                val event=awaitPointerEvent()
                if(event.changes.count {it.pressed}>1) {
                    zoomCallback((latestZoom*event.calculateZoom()).coerceIn(12f,260f))
                    event.changes.forEach {it.consume()}
                }
            } while(event.changes.any {it.pressed})
        }
    }) {
        val labelWidth = if (maxWidth < 300.dp) 87.dp else 114.dp
        val plotWidth = (end / 1_000_000.0 * zoom).coerceIn(
            (maxWidth - labelWidth).value.toDouble().coerceAtLeast(56.0), 20_000.0,
        ).toFloat()
        fun x(time: Long) = (time.toDouble() / end * plotWidth).toFloat()
        val tickSeconds = ((end / 1_000_000.0) / (plotWidth / 60)).roundToInt().coerceAtLeast(1)
        val tickUs = tickSeconds.toLong() * 1_000_000L
        val horizontal = rememberScrollState()
        val density=LocalDensity.current
        LaunchedEffect(focusCursor) {
            if(focusCursor>0) horizontal.animateScrollTo((with(density){x(cursor).dp.roundToPx()}-100).coerceAtLeast(0))
        }
        Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(Modifier.width(labelWidth)) {
                Box(Modifier.height(20.dp).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
                    WorkspaceText(uiText(R.string.ui_7412f69c2d72))
                }
                tracks.forEach { track ->
                    Row(
                        Modifier.fillMaxWidth().height(height).clickable(onClickLabel =
                            if (track.locked) uiText(R.string.ui_46df0c16d7ed) else uiText(R.string.ui_116475aed95a)) { onLock(track) }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        CinemaIcon(when {
                            track.locked -> "lock"
                            track.kind == "audio" -> "audio"
                            track.kind == "graphic" -> "grid"
                            else -> "film"
                        }, Modifier.size(13.dp), if (track.locked) CinemaPalette.Muted else CinemaPalette.Accent)
                        Text(track.name, fontSize = 10.sp, color = CinemaPalette.Text, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Box(Modifier.weight(1f).horizontalScroll(horizontal)) {
                Column(Modifier.width(plotWidth.dp)) {
                    Box(Modifier.fillMaxWidth().height(20.dp).background(CinemaPalette.Control)
                        .pointerInput(end) {
                            detectTapGestures { point -> latestSeek((end * (point.x / size.width).toDouble()).toLong()) }
                        }) {
                        val ticks = (end / tickUs).coerceAtMost(350).toInt()
                        repeat(ticks + 1) { index ->
                            val time = index.toLong() * tickUs
                            val position = x(time)
                            if (position < plotWidth - 30f) {
                                Box(Modifier.offset(x = position.dp).width(1.dp).fillMaxHeight()
                                    .background(CinemaPalette.Border))
                                Text(cinemaTimeUs(time).substringBefore('.'), Modifier.offset(x = (position + 4).dp),
                                    fontSize = 9.sp, color = CinemaPalette.Muted, maxLines = 1)
                            }
                        }
                    }
                    tracks.forEach { track ->
                        Box(Modifier.fillMaxWidth().height(height).padding(bottom = 1.dp)
                            .background(CinemaPalette.Control).pointerInput(end) {
                                detectTapGestures { point -> latestSeek((end * (point.x / size.width).toDouble()).toLong()) }
                            }) {
                            grouped[track.id].orEmpty().forEach { clip ->
                                val tint = when (track.kind) {
                                    "audio" -> Color(0xFF235747)
                                    "graphic" -> Color(0xFF553B6C)
                                    else -> Color(0xFF204962)
                                }
                                val chosen = clip.id == selected
                                var drag by remember(clip.id){mutableFloatStateOf(0f)}
                                var edge by remember(clip.id){mutableIntStateOf(0)}
                                Box(
                                    Modifier.offset(x = (x(clip.start)+if(edge==2)0f else drag).dp)
                                        .width((x(clip.duration)+when(edge){1->-drag;2->drag;else->0f}).coerceAtLeast(2f).dp)
                                        .fillMaxHeight().clip(CinemaPalette.Shape).background(tint)
                                        .border(1.dp, if (chosen) CinemaPalette.Accent else tint, CinemaPalette.Shape)
                                        .pointerInput(clip,plotWidth,end,track.locked) {
                                            if(!track.locked) detectDragGesturesAfterLongPress(
                                                onDragStart={point->edge=if(point.x<12.dp.toPx())1 else if(point.x>size.width-12.dp.toPx())2 else 0;drag=0f;onClip(clip)},
                                                onDragCancel={drag=0f},
                                                onDragEnd={val delta=(drag/plotWidth*end).toLong();drag=0f;onGesture(clip,delta,edge)},
                                                onDrag={change,amount->change.consume();drag+=amount.x/density.density})
                                        }
                                        .clickable { onClip(clip) }.padding(horizontal = 5.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    ClipCachePreview(clip,track.kind=="audio",Modifier.matchParentSize())
                                    Text(when (track.kind) { "audio" -> uiText(R.string.ui_1718e90d59c5); "graphic" -> uiText(R.string.ui_7a72a766f2d7); else -> uiText(R.string.ui_f92fafb4c00a) } +
                                        if (clip.fadeInUs > 0 || clip.fadeOutUs > 0) " · Fade" else "",
                                        Modifier.clip(CinemaPalette.Shape).background(Color(0x99000000)).padding(horizontal = 4.dp),
                                        fontSize = 9.sp,
                                        color = CinemaPalette.Text, maxLines = 1, overflow = TextOverflow.Clip)
                                }
                            }
                        }
                    }
                }
                Canvas(Modifier.matchParentSize()) {
                    val position = x(cursor).dp.toPx().coerceIn(0f, (size.width - 1f).coerceAtLeast(0f))
                    markers.forEach {marker->val mx=x(marker.timeUs).dp.toPx();drawLine(Color(0xFFFFC447),Offset(mx,0f),Offset(mx,size.height),1.dp.toPx())}
                    drawLine(CinemaPalette.Accent, Offset(position, 0f), Offset(position, size.height), 1.dp.toPx())
                }
            }
        }
    }
}

@Composable
private fun ClipInspector(
    store:ProjectStore, project:Project,
    clip: ProjectStore.TimelineClip,
    track: ProjectStore.Track,
    tracks: List<ProjectStore.Track>,
    tab: Int,
    onTab: (Int) -> Unit,
    onClose: () -> Unit,
    onApply: (target: String, start: Long, offset: Long, duration: Long, duplicate: Boolean,
        fadeIn: Long, fadeOut: Long) -> Unit,
) {
    var start by rememberSaveable { mutableStateOf((clip.start / 1000).toString()) }
    var offset by rememberSaveable { mutableStateOf((clip.offset / 1000).toString()) }
    var duration by rememberSaveable { mutableStateOf((clip.duration / 1000).toString()) }
    var fadeIn by rememberSaveable { mutableStateOf((clip.fadeInUs / 1000).toString()) }
    var fadeOut by rememberSaveable { mutableStateOf((clip.fadeOutUs / 1000).toString()) }
    var target by rememberSaveable { mutableStateOf(clip.track) }
    var error by remember { mutableStateOf("") }
    fun apply(duplicate: Boolean) {
        runCatching {
            val values = listOf(start to clip.start, offset to clip.offset, duration to clip.duration,
                fadeIn to clip.fadeInUs, fadeOut to clip.fadeOutUs).map { (text, original) ->
                val milliseconds = text.toLongOrNull() ?: error(uiText(R.string.ui_272bded3f1ff))
                if (milliseconds == original / 1000) original else Math.multiplyExact(milliseconds, 1000L)
            }
            onApply(target, values[0], values[1], values[2], duplicate, values[3], values[4])
        }.onFailure { error = it.message ?: uiText(R.string.ui_354f0fb38ae2) }
    }
    val prefs=remember(project.id){StudioSettings.prefs(store.context,project.id)}
    val parameters=remember(clip.id){mutableStateMapOf<String,Float>().apply {
        CLIP_PARAMETER_DEFAULTS.forEach {(key,default)->put(key,prefs.getFloat("${key}_${clip.id}",default))}
    }}
    DisposableEffect(prefs,clip.id) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener {_,_->
            CLIP_PARAMETER_DEFAULTS.forEach {(key,default)->parameters[key]=prefs.getFloat("${key}_${clip.id}",default)}
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val audioOnly = track.kind == "audio"
    val titles = if (audioOnly) listOf(uiText(R.string.drawer_tab_sound), uiText(R.string.drawer_tab_timing))
        else listOf(uiText(R.string.drawer_tab_video), uiText(R.string.drawer_tab_sound), uiText(R.string.drawer_tab_timing))
    val current = tab.coerceIn(0, titles.lastIndex)
    val page = if (audioOnly) current + 1 else current
    @Composable fun parameter(key: String, label: String, range: ClosedFloatingPointRange<Float>) {
        WorkspaceSlider(label,"%.2f".format(parameters.getValue(key)),
            parameters.getValue(key).coerceIn(range),range,{parameters[key]=it},
            onFinished={store.setClipParameters(clip.id,mapOf(key to parameters.getValue(key)))})
    }
    StudioDrawer(uiText(R.string.ui_5f6456fad7b4), onClose, width = 290.dp, dim = false,
        tabs = if (track.locked) emptyList() else titles, tab = current, onTab = onTab,
        footer = if (track.locked || page != 2) null else {
            {
                if (error.isNotEmpty()) WorkspaceText(error, color = CinemaPalette.Danger)
                WorkspaceAction(uiText(R.string.ui_b4d30cae5289), Modifier.fillMaxWidth(), active = true) { apply(false) }
                WorkspaceAction(uiText(R.string.ui_00fea8a656bd), Modifier.fillMaxWidth(), icon = "plus") { apply(true) }
            }
        }) {
        if (track.locked) {
            WorkspaceText(uiText(R.string.ui_e8661e1c2377))
        } else when (page) {
            0 -> {
                parameter("scale", uiText(R.string.ui_e037e967d3d8), .1f..4f)
                parameter("x", uiText(R.string.ui_b3623749f82b), -1f..1f)
                parameter("y", uiText(R.string.ui_444abafa73a0), -1f..1f)
                parameter("rotation", uiText(R.string.ui_2d4cea926054), -180f..180f)
                parameter("opacity", uiText(R.string.ui_94a43d8b2012), 0f..1f)
            }
            1 -> parameter("clipGain", uiText(R.string.ui_2e0b986d244a), 0f..2f)
            else -> {
                WorkspaceField(start, uiText(R.string.ui_8b84e0494243), { start = it }, Modifier.fillMaxWidth())
                WorkspaceField(offset, uiText(R.string.ui_5221bc68b8ee), { offset = it }, Modifier.fillMaxWidth())
                WorkspaceField(duration, uiText(R.string.ui_dad79656d336), { duration = it }, Modifier.fillMaxWidth())
                WorkspaceField(fadeIn, uiText(R.string.ui_a0f737b7d304), { fadeIn = it }, Modifier.fillMaxWidth())
                WorkspaceField(fadeOut, uiText(R.string.ui_ad4526977520), { fadeOut = it }, Modifier.fillMaxWidth())
                WorkspaceText(uiText(R.string.ui_3ecf2ec6a40c))
                tracks.filter { it.kind == track.kind && !it.locked }.forEach {
                    WorkspaceAction(it.name, Modifier.fillMaxWidth(), active = target == it.id) { target = it.id }
                }
            }
        }
    }
}

@Composable
private fun TrackDialog(
    store: ProjectStore,
    project: Project,
    tracks: List<ProjectStore.Track>,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("video") }
    var rename by rememberSaveable { mutableStateOf<String?>(null) }
    StudioDrawer(uiText(R.string.ui_7412f69c2d72), onDismiss, side = DrawerSide.LEFT, width = 300.dp, footer = {
        WorkspaceAction(uiText(R.string.ui_b4d30cae5289), Modifier.fillMaxWidth(), active = true, enabled = name.isNotBlank()) {
            val id = rename
            if (id == null) store.addTrack(project.id, name, kind) else store.renameTrack(id, name)
            name = ""; rename = null
            onSaved()
        }
    }) {
                WorkspaceField(name, uiText(R.string.ui_0918b4ba9268), { name = it }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("video" to uiText(R.string.ui_f92fafb4c00a), "graphic" to uiText(R.string.ui_f573c252a73d), "audio" to uiText(R.string.ui_6a40ca96136a)).forEach { (value, label) ->
                        WorkspaceAction(label, Modifier.weight(1f), active = rename == null && kind == value) {
                            kind = value
                            rename = null
                        }
                    }
                }
                WorkspaceText(uiText(R.string.ui_805477bd3ad9))
                tracks.forEach { track ->
                    Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                        WorkspaceAction("↑",enabled=!track.locked){store.moveTrack(project.id,track.id,-1);onSaved()}
                        WorkspaceAction("↓",enabled=!track.locked){store.moveTrack(project.id,track.id,1);onSaved()}
                        if(track.kind!="audio") WorkspaceAction(if(track.hidden)uiText(R.string.ui_1e5bec3aab1c) else uiText(R.string.ui_0a2a4b837761)){
                            store.hideTrack(track.id,!track.hidden);onSaved()
                        }
                    }
                    WorkspaceAction(track.name, Modifier.fillMaxWidth(), active = rename == track.id) {
                        rename = track.id
                        name = track.name
                    }
                }
    }
}
