package com.mallstorm.cinemastudio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private data class ExportResultFile(val name: String, val uri: Uri?, val path: String)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun ExportScreen(store: ProjectStore, project: Project, onBusy: (Boolean) -> Unit) {
    val context = LocalContext.current
    val plan = remember(project.id) { CompositionPlan.from(store, project.id) }
    val visualCount = plan.tracks.filter { it.kind != "audio" }.sumOf { it.clips.size }
    val settings = remember(project.id) { StudioSettings.prefs(context, project.id) }
    var height by rememberSaveable {
        mutableIntStateOf(settings.getInt("export_size", 1080).takeIf { it in listOf(720, 1080) } ?: 1080)
    }
    var canvas by rememberSaveable { mutableStateOf(CanvasFormat.from(settings.getString("export_canvas", null))) }
    var fps by rememberSaveable {
        mutableIntStateOf(projectFrameRate(settings, project.mode))
    }
    var quality by rememberSaveable {
        mutableStateOf(ExportQuality.entries.firstOrNull {
            it.name == settings.getString("export_quality", null)
        } ?: ExportQuality.STANDARD)
    }
    var useRange by rememberSaveable { mutableStateOf(false) }
    var startText by rememberSaveable { mutableStateOf("0") }
    var endText by rememberSaveable { mutableStateOf(timelineSeconds(plan.durationUs)) }
    val startUs = if (useRange) parseTimelineSeconds(startText) else 0L
    val endUs = if (useRange) parseTimelineSeconds(endText) else plan.durationUs
    val validRange = startUs != null && endUs != null && startUs < endUs && endUs <= plan.durationUs
    val requested = RenderFormat(canvas.size(height), fps, canvas)
    val profileKey = requested to quality
    var capabilities by remember { mutableStateOf<AvcExportCapabilities?>(null) }
    var codecCheckFailed by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf<Pair<Pair<RenderFormat, ExportQuality>, EncoderChoice?>?>(null) }
    LaunchedEffect(Unit) {
        capabilities = withContext(Dispatchers.IO) { runCatching { AvcExportCapabilities.read() }.getOrNull() }
        codecCheckFailed = capabilities == null
    }
    LaunchedEffect(profileKey, capabilities) {
        val encoders = capabilities ?: return@LaunchedEffect
        checked = profileKey to withContext(Dispatchers.IO) { encoders.select(requested, quality) }
    }
    LaunchedEffect(profileKey, height) {
        settings.edit().putString("export_canvas", canvas.name).putInt("export_fps", fps)
            .putInt("export_size", height).putString("export_quality", quality.name).apply()
    }
    val selection = checked?.takeIf { it.first == profileKey }
    val encoder = selection?.second
    var name by rememberSaveable { mutableStateOf(project.name) }
    var status by remember { mutableStateOf("Готов к экспорту") }
    var failed by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var progressKnown by remember { mutableStateOf(false) }
    var exportJobId by remember {mutableStateOf<String?>(null)}
    var transformer by remember { mutableStateOf<Transformer?>(null) }
    var output by remember { mutableStateOf<File?>(null) }
    var completed by remember { mutableStateOf<File?>(null) }
    var result by remember { mutableStateOf<ExportResultFile?>(null) }
    val scope = rememberCoroutineScope()
    var preparation by remember { mutableStateOf<Job?>(null) }
    var preparing by remember { mutableStateOf(false) }
    val busy = preparing || transformer != null || completed != null
    val latestBusy by rememberUpdatedState(onBusy)
    SideEffect { latestBusy(busy) }
    DisposableEffect(Unit) {
        onDispose {
            transformer?.cancel()
            if(output!=null || completed!=null)store.exportState(exportJobId,"cancelled")
            output?.delete()
            completed?.delete()
            latestBusy(false)
        }
    }
    LaunchedEffect(transformer) {
        val running = transformer ?: return@LaunchedEffect
        val holder = ProgressHolder()
        while (transformer === running) {
            if (running.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                progressKnown = true
                progress = holder.progress
            }
            delay(250)
        }
    }
    LaunchedEffect(completed) {
        val file = completed ?: return@LaunchedEffect
        try {
            result = withContext(Dispatchers.IO) {
                store.exportState(exportJobId,"publishing")
                val published=publishVideo(context,file){uri->store.exportState(exportJobId,"publishing",uri)}
                store.exportState(exportJobId,"done",published.uri)
                published
            }
            status = if (result?.uri != null) "Сохранено в галерею" else "Сохранено на устройстве"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed = true
            store.exportState(exportJobId,"failed")
            status = "Ошибка сохранения. ${error.message.orEmpty()}"
        } finally {
            file.delete()
            completed = null
        }
    }

    suspend fun prepareExport(profile: EncoderChoice, fromUs: Long, toUs: Long) {
        failed = false
        result = null
        progress = 0
        progressKnown = false
        try {
            val composition = withContext(Dispatchers.IO) {
                MediaCompositionEngine.build(context, plan.window(fromUs, toUs), profile.format, settings)
            }
            val safeName = name.trim().replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(60).ifBlank { "Cinema" }
            val file = File(context.cacheDir, "$safeName-${UUID.randomUUID().toString().take(8)}.mp4")
            val estimated=((toUs-fromUs)/1_000_000.0*(profile.bitrate/8.0+24000)).toLong()
            require(context.cacheDir.usableSpace>estimated+128L*1024*1024){"Недостаточно места для экспорта и резерва 128 МБ"}
            exportJobId=store.beginExportJob(project.id,file)
            output = file
            val encoding = DefaultEncoderFactory.Builder(context)
                .setEnableFallback(false)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(profile.bitrate).build())
                .build()
            val renderer = Transformer.Builder(context).setAudioMixerFactory(StudioMixerFactory(settings))
                .setEncoderFactory(encoding)
                .setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
                .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        transformer = null
                        output = null
                        val size = profile.format.size
                        if (exportResult.width != size.width || exportResult.height != size.height) {
                            file.delete()
                            store.exportState(exportJobId,"failed")
                            failed = true
                            status = "Кодер выдал ${exportResult.width} × ${exportResult.height}. Ожидалось $size"
                            return
                        }
                        completed = file
                        progress = 100
                        progressKnown = true
                        status = "Сохранение…"
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        transformer = null
                        output = null
                        file.delete()
                        store.exportState(exportJobId,"failed")
                        failed = true
                        status = "Ошибка экспорта. ${exportException.message.orEmpty()}"
                    }
                }).build()
            transformer = renderer
            status = "Экспорт…"
            renderer.start(composition, file.absolutePath)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            transformer?.cancel()
            transformer = null
            output?.delete()
            output = null
            store.exportState(exportJobId,"failed")
            failed = true
            status = error.message ?: "Ошибка экспорта"
        }
    }

    fun startExport() {
        if (busy || !validRange) return
        val profile = encoder ?: return
        val from = startUs ?: return
        val to = endUs ?: return
        preparing = true
        status = "Подготовка композиции…"
        preparation = scope.launch {
            try {
                prepareExport(profile, from, to)
            } finally {
                preparing = false
                preparation = null
            }
        }
    }


    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspaceRail(Modifier.width(94.dp)) {
            listOf(720, 1080).forEach { preset ->
                WorkspaceAction("${preset}p", Modifier.fillMaxWidth(), icon = "film", enabled = !busy,
                    active = height == preset) { height = preset }
            }
        }
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading(project.name, "MP4")
            WorkspaceText("${visualCount} видеоклипов и титров  ·  ${cinemaTimeUs(plan.durationUs)}")
            WorkspaceDivider()
            WorkspaceHeading("Экспорт", if (progressKnown) "$progress%" else null)
            if (progressKnown) WorkspaceProgress(progress / 100f, Modifier.fillMaxWidth())
            WorkspaceText(if (visualCount == 0) "Добавьте видео или графику на шкалу" else status,
                color = if (failed) CinemaPalette.Danger else CinemaPalette.Text)
            result?.let { file ->
                WorkspaceText(file.name, color = CinemaPalette.Success)
                if (file.uri == null) WorkspaceText(file.path)
                else Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    WorkspaceAction("Открыть", icon = "play") {
                        if (!openExport(context, file.uri, share = false)) status = "Нет приложения для открытия видео"
                    }
                    WorkspaceAction("Поделиться") {
                        if (!openExport(context, file.uri, share = true)) status = "Нет приложения для отправки видео"
                    }
                }
            }
        }
        WorkspacePanel(Modifier.weight(.7f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading("Параметры файла")
            if (!busy) WorkspaceField(name, "Имя файла", { name = it }, Modifier.fillMaxWidth())
            else WorkspaceText(name)
            WorkspaceText("Формат кадра")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                CanvasFormat.entries.forEach { aspect ->
                    WorkspaceAction(aspect.label, Modifier.weight(1f), active = canvas == aspect, enabled = !busy) {
                        canvas = aspect
                    }
                }
            }
            WorkspaceText("Частота проекта")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(24, 25, 30).forEach { rate ->
                    WorkspaceAction("$rate", Modifier.weight(1f), active = fps == rate, enabled = !busy) { fps = rate }
                }
            }
            WorkspaceText("Качество H.264")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ExportQuality.entries.forEach { option ->
                    WorkspaceAction(option.label, Modifier.weight(1f), active = quality == option, enabled = !busy) {
                        quality = option
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                WorkspaceAction("Весь проект", Modifier.weight(1f), active = !useRange, enabled = !busy) { useRange = false }
                WorkspaceAction("Диапазон", Modifier.weight(1f), active = useRange, enabled = !busy) { useRange = true }
            }
            if (useRange && !busy) {
                WorkspaceField(startText, "Начало, с", { startText = it }, Modifier.fillMaxWidth())
                WorkspaceField(endText, "Конец, с", { endText = it }, Modifier.fillMaxWidth())
                if (!validRange) WorkspaceText("Конец должен быть после начала и внутри шкалы", color = CinemaPalette.Danger)
            }
            when {
                codecCheckFailed -> WorkspaceText("Не удалось получить список кодеров H.264", color = CinemaPalette.Danger)
                selection == null -> WorkspaceText("Проверка кодера H.264…")
                encoder == null -> WorkspaceText("Кодер не поддерживает ${requested.size} при $fps кадр/с",
                    color = CinemaPalette.Danger)
                else -> {
                    WorkspaceValue("${encoder.format.size}  ·  $fps кадр/с")
                    WorkspaceText("H.264 / AAC  ·  ${encoder.bitrate / 1000} кбит/с")
                    if (encoder.format.size != requested.size) {
                        WorkspaceText("Размер адаптирован к кодеру. Исходный запрос ${requested.size}")
                    }
                    if (validRange) {
                        WorkspaceText("Длительность файла ${cinemaTimeUs(endUs - startUs)}")
                    }
                }
            }
            WorkspaceAction("Экспорт MP4", Modifier.fillMaxWidth(), icon = "download",
                active = true, enabled = !busy && visualCount > 0 && validRange && encoder != null) { startExport() }
            if (preparing || transformer != null) WorkspaceAction("Отменить", Modifier.fillMaxWidth(), danger = true) {
                preparation?.cancel()
                transformer?.cancel()
                transformer = null
                output?.delete()
                output = null
                progressKnown = false
                store.exportState(exportJobId,"cancelled")
                status = "Экспорт отменён"
            }
        }
    }
}

private fun publishVideo(context: Context, file: File,pending:(Uri)->Unit={}): ExportResultFile {
    if (Build.VERSION.SDK_INT < 29) {
        val destination = File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: context.filesDir, file.name)
        file.copyTo(destination, overwrite = false)
        return ExportResultFile(file.name, null, destination.absolutePath)
    }
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CinemaStudioPro")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Недоступна галерея")
    try {
        pending(uri)
        requireNotNull(resolver.openOutputStream(uri)) { "Не удалось открыть файл назначения" }
            .use { out -> file.inputStream().use { it.copyTo(out) } }
        check(resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)==1){"Не удалось опубликовать файл"}
        return ExportResultFile(file.name, uri, uri.toString())
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
}

private fun openExport(context: Context, uri: Uri, share: Boolean): Boolean = runCatching {
    val intent = if (share) Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
    } else Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(if (share) Intent.createChooser(intent, "Поделиться видео") else intent)
}.isSuccess
