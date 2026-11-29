package com.mallstorm.cinemastudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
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
            if(CLIP_PARAMETER_DEFAULTS.keys.any {key?.startsWith(it+"_")==true}) parameterVersion++
        }
        workspace.registerOnSharedPreferenceChangeListener(listener)
        onDispose {workspace.unregisterOnSharedPreferenceChangeListener(listener)}
    }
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
    var status by remember { mutableStateOf(if (fromCapture && initialClip != null) "Дубль добавлен" else "") }
    var importing by remember { mutableStateOf(false) }
    var importTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var importDialog by rememberSaveable { mutableStateOf(false) }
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
                    status = "Материал добавлен"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    status = error.message ?: "Ошибка импорта"
                } finally {
                    importing = false
                }
            }
        }
    }

    if(voiceDialog) VoiceoverDialog(store,project,cursor,{voiceDialog=false}) {id->
        voiceDialog=false;clips=store.timeline(project.id);tracks=store.tracks(project.id);selected=id;status="Озвучка добавлена"
    }
    if(titleDialog) TitleDialog(store,project,cursor,{titleDialog=false}) {id->
        titleDialog=false;clips=store.timeline(project.id);tracks=store.tracks(project.id);selected=id;status="Титр добавлен"
    }
    if (importDialog) AlertDialog(
        onDismissRequest = { importDialog = false },
        title = { Text("Импорт на дорожку") },
        text = {
            Column(
                Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val destinations = tracks.filter { !it.locked }
                if (destinations.isEmpty()) WorkspaceText("Нет доступных дорожек")
                destinations.forEach { track ->
                    WorkspaceAction(track.name, Modifier.fillMaxWidth(), icon = if (track.kind == "audio") "audio" else "film") {
                        importTrackId = track.id
                        importDialog = false
                        picker.launch(if (track.kind == "graphic") arrayOf("image/png", "image/jpeg") else arrayOf("${track.kind}/*"))
                    }
                }
            }
        },
        confirmButton = { WorkspaceAction("Закрыть") { importDialog = false } },
    )
    if (trackDialog) TrackDialog(store, project, tracks, onDismiss = { trackDialog = false }) {
        tracks = store.tracks(project.id)
        trackDialog = false
    }

    val clip = clips.firstOrNull { it.id == selected }
    val track = tracks.firstOrNull { it.id == clip?.track }
    val history = remember(clips, tracks,parameterVersion) { store.historyState(project.id) }
    val end = (clips.maxOfOrNull { it.start + it.duration } ?: 0L).coerceAtLeast(1_000_000L)
    fun moveCursor(time: Long) {
        cursor = time.coerceIn(0L, end)
        projectSeek = MonitorSeek(cursor)
        if (clip != null && cursor >= clip.start && cursor < clip.start + clip.duration) {
            seek = MonitorSeek(cursor - clip.start)
        }
    }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspaceRail(Modifier.width(88.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceAction("Снять", Modifier.fillMaxWidth(), icon = "camera", active = true) {
                onCamera(cursor, track?.id?.takeIf { track.kind == "video" && !track.locked })
            }
            WorkspaceAction(if (importing) "Импорт…" else "Импорт", Modifier.fillMaxWidth(), icon = "folder",
                enabled = !importing) { importDialog = true }
            WorkspaceAction("Озвучка",Modifier.fillMaxWidth(),icon="audio"){voiceDialog=true}
            WorkspaceAction("Титр",Modifier.fillMaxWidth(),icon="grid"){titleDialog=true}
            WorkspaceAction("Привязка",Modifier.fillMaxWidth(),active=snapping){
                snapping=!snapping;workspace.edit().putBoolean("snap",snapping).apply()
            }
            WorkspaceAction("Убрать разрыв",Modifier.fillMaxWidth()){
                runCatching {store.closeGap(project.id,cursor)}.onSuccess {
                    cursor=it;clips=store.timeline(project.id);projectSeek=MonitorSeek(cursor)
                }.onFailure {status=it.message ?: "Ошибка закрытия разрыва"}
            }
            WorkspaceAction("Медиа", Modifier.fillMaxWidth(), icon = "film", onClick = onMedia)
            WorkspaceDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                WorkspaceAction("↶", Modifier.weight(1f).semantics { contentDescription = "Отменить команду" }, enabled = history.canUndo) {
                    runCatching { store.undoEdit(project.id) }.onSuccess { id ->
                        selected = id
                        clips = store.timeline(project.id)
                        clips.firstOrNull { it.id == id }?.let { moveCursor(it.start) }
                        status = "Команда отменена"
                    }.onFailure { status = it.message ?: "Не удалось отменить команду" }
                }
                WorkspaceAction("↷", Modifier.weight(1f).semantics { contentDescription = "Повторить команду" }, enabled = history.canRedo) {
                    runCatching { store.redoEdit(project.id) }.onSuccess { id ->
                        selected = id
                        clips = store.timeline(project.id)
                        clips.firstOrNull { it.id == id }?.let { moveCursor(it.start) }
                        status = "Команда повторена"
                    }.onFailure { status = it.message ?: "Не удалось повторить команду" }
                }
            }
            WorkspaceAction("Разрез", Modifier.fillMaxWidth(), icon = "split",
                enabled = clip != null && track?.locked == false && cursor > clip.start && cursor < clip.start + clip.duration) {
                val current = clip ?: return@WorkspaceAction
                runCatching { store.split(current.id, cursor) }
                    .onSuccess { clips = store.timeline(project.id); status = "Клип разрезан" }
                    .onFailure { status = it.message ?: "Разрез невозможен" }
            }
            WorkspaceAction("Склеить", Modifier.fillMaxWidth(), enabled = clip != null && track?.locked == false) {
                if (clip != null) runCatching { store.joinClips(clip.id) }.onSuccess { id ->
                    selected = id
                    clips = store.timeline(project.id)
                    status = "Части склеены"
                }.onFailure { status = it.message ?: "Не удалось склеить части" }
            }
            WorkspaceAction("Клип", Modifier.fillMaxWidth(), icon = "settings", enabled = clip != null,
                active = inspector && clip != null) { inspector = !inspector }
            WorkspaceAction("Дорожки", Modifier.fillMaxWidth(), icon = "plus") { trackDialog = true }
            if (clip?.linkGroup != null) WorkspaceAction(
                "Разъединить", Modifier.fillMaxWidth(), enabled = track?.locked == false,
            ) {
                runCatching { store.unlinkClip(clip.id) }.onSuccess {
                    clips = store.timeline(project.id)
                    status = "Видео и звук разъединены"
                }.onFailure { status = it.message ?: "Не удалось разъединить клипы" }
            }
            WorkspaceAction(if (fromCapture && clip?.id == sourceId) "Убрать дубль" else "Удалить",
                Modifier.fillMaxWidth(), icon = "trash", danger = true,
                enabled = clip != null && track?.locked == false) {
                if (clip != null) runCatching { store.deleteClip(clip.id) }.onSuccess {
                    clips = store.timeline(project.id)
                    selected = null
                    status = "Клип убран со шкалы"
                }.onFailure { status = it.message ?: "Не удалось убрать клип" }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WorkspacePanel(Modifier.weight(1f).fillMaxWidth(), PaddingValues(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    WorkspaceAction("Проект", active = previewProject) {
                        projectSeek = MonitorSeek(cursor)
                        previewProject = true
                    }
                    WorkspaceAction("Исходник", enabled = clip != null, active = !previewProject) {
                        if (clip != null) seek = MonitorSeek((cursor - clip.start).coerceIn(0L, clip.duration))
                        previewProject = false
                    }
                    val frameRate=FrameRate(projectFrameRate(workspace,project.mode))
                    WorkspaceAction("‹"){moveCursor(frameRate.frameUs((frameRate.frameAt(cursor)-1).coerceAtLeast(0)))}
                    WorkspaceAction("›"){moveCursor(frameRate.frameUs(frameRate.frameAt(cursor)+1))}
                    WorkspaceAction("К курсору"){focusCursor++}
                    Spacer(Modifier.weight(1f))
                    WorkspaceValue(cinemaTimeUs(cursor))
                }
                if (previewProject) {
                    ProjectMonitor(project, composition, cursor, projectSeek, Modifier.weight(1f).fillMaxWidth()) {
                        cursor = it.coerceIn(0L, end)
                    }
                } else {
                    ClipMonitor(
                        clip?.let { MonitorSource(it.path, it.offset, it.duration) },
                        Modifier.weight(1f).fillMaxWidth(), seek = seek, audioOnly = track?.kind == "audio",
                        imageOnly = track?.kind == "graphic",
                        onPosition = { position -> if (clip != null) cursor = clip.start + position.coerceIn(0L, clip.duration) },
                    )
                }
            }
            WorkspacePanel(Modifier.weight(1f).fillMaxWidth(), PaddingValues(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    WorkspaceText("Шкала времени", Modifier.weight(1f), CinemaPalette.Text)
                    if (status.isNotEmpty()) {
                        Text(status, Modifier.weight(1f), fontSize = 10.sp, color = CinemaPalette.Muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    WorkspaceText("Масштаб")
                    CinemaSlider(zoom, 12f, 120f, Modifier.width(78.dp), label = "Масштаб шкалы") { zoom = it }
                }
                Timeline(
                    tracks, clips, end, cursor, zoom, selected, Modifier.fillMaxWidth().weight(1f),
                    focusCursor=focusCursor,onZoom={zoom=it},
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
                            val aligned=if(snapping)store.snapTime(project.id,start,cursor,item.id,40_000) else start
                            val shift=start-item.start
                            val offset=if(edge==1)item.offset+shift else item.offset
                            val duration=when(edge){1->item.duration-shift;2->(item.duration+delta).coerceAtLeast(1);else->item.duration}
                            store.editClip(item.id,item.track,if(edge==0)aligned else start,offset,duration,
                                fadeInUs=item.fadeInUs.coerceAtMost(duration),fadeOutUs=item.fadeOutUs.coerceAtMost(duration))
                        }.onSuccess {selected=item.id;clips=store.timeline(project.id);status="Клип сохранён"}
                            .onFailure {status=it.message ?: "Изменение отклонено"}
                    },
                    onLock = { store.lockTrack(it.id, !it.locked); tracks = store.tracks(project.id) },
                )
            }
        }
        if (inspector && clip != null && track != null) {
            key(clip) {
                ClipInspector(store,project,clip, track, tracks, Modifier.weight(.48f).fillMaxHeight()) { target, start, offset, duration, duplicate, fadeIn, fadeOut ->
                    val aligned=if(snapping) store.snapTime(project.id,start,cursor,clip.id,40_000) else start
                    val id = store.editClip(clip.id, target, aligned, offset, duration, duplicate, fadeIn, fadeOut)
                    clips = store.timeline(project.id)
                    selected = id
                    cursor = start
                    seek = MonitorSeek(0)
                    projectSeek = MonitorSeek(start)
                    status = if (duplicate) "Клип дублирован" else "Клип сохранён"
                    inspector = false
                }
            }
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
    onGesture:(ProjectStore.TimelineClip,Long,Int)->Unit,
) {
    val latestZoom by rememberUpdatedState(zoom)
    val zoomCallback by rememberUpdatedState(onZoom)
    val height = 36.dp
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
                Box(Modifier.height(23.dp).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
                    WorkspaceText("Дорожки")
                }
                tracks.forEach { track ->
                    Row(
                        Modifier.fillMaxWidth().height(height).clickable(onClickLabel =
                            if (track.locked) "Разблокировать дорожку" else "Заблокировать дорожку") { onLock(track) }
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
                    Box(Modifier.fillMaxWidth().height(23.dp).background(CinemaPalette.Control)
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
                                    Text(when (track.kind) { "audio" -> "Аудио"; "graphic" -> "Титр"; else -> "Видео" } +
                                        if (clip.fadeInUs > 0 || clip.fadeOutUs > 0) " · Fade" else "", fontSize = 10.sp,
                                        color = CinemaPalette.Text, maxLines = 1, overflow = TextOverflow.Clip)
                                }
                            }
                        }
                    }
                }
                Canvas(Modifier.matchParentSize()) {
                    val position = x(cursor).dp.toPx().coerceIn(0f, (size.width - 1f).coerceAtLeast(0f))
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
    modifier: Modifier,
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
                val milliseconds = text.toLongOrNull() ?: error("Введите целое число миллисекунд")
                if (milliseconds == original / 1000) original else Math.multiplyExact(milliseconds, 1000L)
            }
            onApply(target, values[0], values[1], values[2], duplicate, values[3], values[4])
        }.onFailure { error = it.message ?: "Ошибка сохранения" }
    }
    WorkspacePanel(modifier.verticalScroll(rememberScrollState())) {
        WorkspaceHeading("Параметры клипа")
        if (track.locked) {
            WorkspaceText("Дорожка заблокирована")
        } else {
            WorkspaceField(start, "Позиция, мс", { start = it }, Modifier.fillMaxWidth())
            WorkspaceField(offset, "Начало исходника, мс", { offset = it }, Modifier.fillMaxWidth())
            WorkspaceField(duration, "Длительность, мс", { duration = it }, Modifier.fillMaxWidth())
            WorkspaceField(fadeIn, "Fade in, мс", { fadeIn = it }, Modifier.fillMaxWidth())
            WorkspaceField(fadeOut, "Fade out, мс", { fadeOut = it }, Modifier.fillMaxWidth())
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
            val properties=if(track.kind=="audio") listOf(Triple("clipGain","Уровень клипа",0f..2f)) else listOf(
                Triple("scale","Масштаб",.1f..4f),Triple("x","Позиция X",-1f..1f),
                Triple("y","Позиция Y",-1f..1f),Triple("rotation","Поворот",-180f..180f),
                Triple("opacity","Прозрачность",0f..1f),Triple("clipGain","Уровень клипа",0f..2f))
            properties.forEach {(key,label,range)-> WorkspaceSlider(label,"%.2f".format(parameters.getValue(key)),
                parameters.getValue(key).coerceIn(range),range,{parameters[key]=it},
                onFinished={store.setClipParameters(clip.id,mapOf(key to parameters.getValue(key)))})
            }
            WorkspaceText("Дорожка")
            tracks.filter { it.kind == track.kind && !it.locked }.forEach {
                WorkspaceAction(it.name, Modifier.fillMaxWidth(), active = target == it.id) { target = it.id }
            }
            if (error.isNotEmpty()) WorkspaceText(error, color = CinemaPalette.Danger)
            WorkspaceAction("Сохранить", Modifier.fillMaxWidth(), active = true) { apply(false) }
            WorkspaceAction("Дублировать", Modifier.fillMaxWidth(), icon = "plus") { apply(true) }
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
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Дорожки") },
        text = {
            Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                WorkspaceField(name, "Название", { name = it }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("video" to "Видео", "graphic" to "Графика", "audio" to "Звук").forEach { (value, label) ->
                        WorkspaceAction(label, Modifier.weight(1f), active = rename == null && kind == value) {
                            kind = value
                            rename = null
                        }
                    }
                }
                WorkspaceText("Переименовать дорожку")
                tracks.forEach { track ->
                    Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                        WorkspaceAction("↑",enabled=!track.locked){store.moveTrack(project.id,track.id,-1);onSaved()}
                        WorkspaceAction("↓",enabled=!track.locked){store.moveTrack(project.id,track.id,1);onSaved()}
                        if(track.kind!="audio") WorkspaceAction(if(track.hidden)"Показать" else "Скрыть"){
                            store.hideTrack(track.id,!track.hidden);onSaved()
                        }
                    }
                    WorkspaceAction(track.name, Modifier.fillMaxWidth(), active = rename == track.id) {
                        rename = track.id
                        name = track.name
                    }
                }
            }
        },
        confirmButton = {
            WorkspaceAction("Сохранить", active = true, enabled = name.isNotBlank()) {
                val id = rename
                if (id == null) store.addTrack(project.id, name, kind) else store.renameTrack(id, name)
                onSaved()
            }
        },
        dismissButton = { WorkspaceAction("Отмена", onClick = onDismiss) },
    )
}
