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
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val videoCount = plan.tracks.filter { it.kind == "video" }.sumOf { it.clips.size }
    var height by rememberSaveable { mutableIntStateOf(1080) }
    var name by rememberSaveable { mutableStateOf(project.name) }
    var status by remember { mutableStateOf("Готов к экспорту") }
    var failed by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var progressKnown by remember { mutableStateOf(false) }
    var transformer by remember { mutableStateOf<Transformer?>(null) }
    var output by remember { mutableStateOf<File?>(null) }
    var completed by remember { mutableStateOf<File?>(null) }
    var result by remember { mutableStateOf<ExportResultFile?>(null) }
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    val busy = preparing || transformer != null || completed != null
    val latestBusy by rememberUpdatedState(onBusy)
    SideEffect { latestBusy(busy) }
    DisposableEffect(Unit) {
        onDispose {
            transformer?.cancel()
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
            result = withContext(Dispatchers.IO) { publishVideo(context, file) }
            status = if (result?.uri != null) "Сохранено в галерею" else "Сохранено на устройстве"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed = true
            status = "Ошибка сохранения. ${error.message.orEmpty()}"
        } finally {
            file.delete()
            completed = null
        }
    }

    suspend fun prepareExport() {
        failed = false
        result = null
        progress = 0
        progressKnown = false
        try {
            val composition = withContext(Dispatchers.IO) {
                MediaCompositionEngine.build(context, plan, height, StudioSettings.prefs(context, project.id))
            }
            val safeName = name.trim().replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(60).ifBlank { "Cinema" }
            val file = File(context.cacheDir, "$safeName-${UUID.randomUUID().toString().take(8)}.mp4")
            output = file
            val renderer = Transformer.Builder(context)
                .setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
                .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        transformer = null
                        output = null
                        completed = file
                        progress = 100
                        progressKnown = true
                        status = "Сохранение…"
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        transformer = null
                        output = null
                        file.delete()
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
            failed = true
            status = error.message ?: "Ошибка экспорта"
        }
    }

    fun startExport() {
        if (busy) return
        preparing = true
        status = "Подготовка композиции…"
        scope.launch {
            try {
                prepareExport()
            } finally {
                preparing = false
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
            WorkspaceText("${videoCount} видеоклипов  ·  ${cinemaTimeUs(plan.durationUs)}")
            WorkspaceDivider()
            WorkspaceHeading("Экспорт", if (progressKnown) "$progress%" else null)
            if (progressKnown) WorkspaceProgress(progress / 100f, Modifier.fillMaxWidth())
            WorkspaceText(if (videoCount == 0) "Добавьте видеоклип в монтаж" else status,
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
            WorkspaceValue("${height}p  ·  H.264 / AAC")
            WorkspaceText("${height * 16 / 9} × $height  ·  30 кадр/с")
            WorkspaceAction("Экспорт MP4", Modifier.fillMaxWidth(), icon = "download",
                active = true, enabled = !busy && videoCount > 0) { startExport() }
            if (transformer != null) WorkspaceAction("Отменить", Modifier.fillMaxWidth(), danger = true) {
                transformer?.cancel()
                transformer = null
                output?.delete()
                output = null
                progressKnown = false
                status = "Экспорт отменён"
            }
        }
    }
}

private fun publishVideo(context: Context, file: File): ExportResultFile {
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
        requireNotNull(resolver.openOutputStream(uri)) { "Не удалось открыть файл назначения" }
            .use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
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
