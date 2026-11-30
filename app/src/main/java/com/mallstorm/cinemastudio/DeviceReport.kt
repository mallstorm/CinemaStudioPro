@file:androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)

package com.mallstorm.cinemastudio

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Build
import android.view.Display
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.DynamicRange
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Facts about this phone for the acceptance report; read on demand, sent only by the user. */
internal fun buildDeviceReport(context: Context): String = buildString {
    appendLine("ОТЧЁТ О ТЕЛЕФОНЕ · Cinema Studio Pro")
    val app = context.packageManager.getPackageInfo(context.packageName, 0)
    appendLine("Приложение: ${app.versionName} (${context.packageName})")
    appendLine("Устройство: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
    appendLine("Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, прошивка ${Build.VERSION.INCREMENTAL}")
    appendLine("Свободно: ${context.filesDir.usableSpace / (1024 * 1024)} МБ")
    appendLine("HDR экрана: ${section { displayHdr(context) }}")

    val manager = context.getSystemService(CameraManager::class.java)
    val tenBit = mutableListOf<String>()
    val recordable = mutableListOf<String>()
    section {
        manager.cameraIdList.forEach { id ->
            appendLine()
            val camera = manager.getCameraCharacteristics(id)
            val features = camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
            if (declaresTenBit(features)) tenBit += id
            appendLine("КАМЕРА $id · ${facing(camera)} · уровень ${level(camera)}")
            appendLine("Ручной режим: сенсор ${yes(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in features)}, " +
                "обработка ${yes(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in features)}")
            appendLine("Фиксация экспозиции ${yes(camera.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true)}, " +
                "баланса белого ${yes(camera.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true)}")
            appendLine("ISO: ${camera.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) ?: "—"}")
            appendLine("Выдержка, нс: ${camera.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) ?: "—"}")
            appendLine("Ближний фокус, дптр: ${camera.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: "—"}")
            appendLine("FPS: ${camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString() ?: "—"}")
            val sizes = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(MediaRecorder::class.java)
                ?.sortedByDescending { it.width * it.height }?.take(6)?.joinToString()
            appendLine("Крупные размеры видео: ${sizes ?: "—"}")
            val torchSteps = if (Build.VERSION.SDK_INT >= 33)
                camera.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) else null
            appendLine("Подсветка ${yes(camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true)}, " +
                "ступеней яркости ${torchSteps ?: 1}")
            appendLine("10-битный вывод: ${yes(declaresTenBit(features))}${profiles(camera)}")
        }
        if (Build.VERSION.SDK_INT >= 30) appendLine("Одновременные камеры: " +
            manager.concurrentCameraIds.joinToString { it.joinToString("+") }.ifBlank { "нет" })
        ""
    }.let { if (it.isNotEmpty()) appendLine(it) }

    appendLine()
    appendLine("ЗАПИСЬ ЧЕРЕЗ CameraX")
    section {
        ProcessCameraProvider.getInstance(context).get().availableCameraInfos.forEach { info ->
            val id = Camera2CameraInfo.from(info).cameraId
            val video = Recorder.getVideoCapabilities(info)
            val ranges = video.supportedDynamicRanges
            if (ranges.any { it != DynamicRange.SDR }) recordable += id
            appendLine("Камера $id: " + ranges.joinToString("; ") { range ->
                val name = if (range == DynamicRange.SDR) "SDR" else if (range == DynamicRange.HLG_10_BIT) "HDR HLG10"
                    else "HDR $range"
                "$name — ${video.getSupportedQualities(range).joinToString(", ") { qualityName(it) }}"
            })
        }
        ""
    }.let { if (it.isNotEmpty()) appendLine(it) }

    appendLine()
    val hevc10 = runCatching { tenBitHevcEncoder() }.getOrNull()
    appendLine("КОДЕРЫ")
    appendLine(section { encoders() })
    appendLine("10-битный HEVC: ${hevc10 ?: "нет"}")
    appendLine()
    append(hdrVerdict(Build.VERSION.SDK_INT, tenBit, recordable, hevc10 != null))
}

internal fun hdrVerdict(sdk: Int, tenBit: List<String>, recordable: List<String>, hevc10: Boolean): String = when {
    sdk < 33 -> "ИТОГ HDR: нужен Android 13 или новее."
    recordable.isNotEmpty() && hevc10 -> "ИТОГ HDR: запись HDR доступна приложениям на камерах ${recordable.joinToString()}. " +
        "В приложении она ещё не реализована."
    tenBit.isNotEmpty() -> "ИТОГ HDR: камеры ${tenBit.joinToString()} объявляют 10 бит, но запись HDR через CameraX " +
        "или 10-битный кодер недоступны."
    else -> "ИТОГ HDR: ни одна камера не отдаёт приложениям 10-битное видео. Записать настоящий HDR это приложение здесь не может."
}

/** 18 is REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT, added in Android 13. */
internal fun declaresTenBit(capabilities: IntArray): Boolean = Build.VERSION.SDK_INT >= 33 && 18 in capabilities

/** One unreadable part must not hide the rest of the report. */
private inline fun section(read: () -> String): String =
    try { read() } catch (error: Exception) { "не удалось прочитать (${error.javaClass.simpleName}: ${error.message})" }

private fun yes(value: Boolean) = if (value) "да" else "нет"

private fun facing(camera: CameraCharacteristics) = when (camera.get(CameraCharacteristics.LENS_FACING)) {
    CameraMetadata.LENS_FACING_FRONT -> "фронтальная"
    CameraMetadata.LENS_FACING_BACK -> "задняя"
    else -> "внешняя"
}

private fun level(camera: CameraCharacteristics) = when (camera.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
    else -> "внешняя"
}

private fun profiles(camera: CameraCharacteristics): String {
    if (Build.VERSION.SDK_INT < 33) return ""
    val supported = camera.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles
        ?: return ""
    val names = supported.filter { it != DynamicRangeProfiles.STANDARD }.map {
        when (it) {
            DynamicRangeProfiles.HLG10 -> "HLG10"
            DynamicRangeProfiles.HDR10 -> "HDR10"
            DynamicRangeProfiles.HDR10_PLUS -> "HDR10+"
            else -> "профиль $it"
        }
    }
    return if (names.isEmpty()) "" else " (${names.joinToString()})"
}

private fun displayHdr(context: Context): String {
    val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    @Suppress("DEPRECATION")
    val types = display.hdrCapabilities?.supportedHdrTypes ?: intArrayOf()
    return if (types.isEmpty()) "нет" else types.joinToString {
        when (it) { 1 -> "Dolby Vision"; 2 -> "HDR10"; 3 -> "HLG"; 4 -> "HDR10+"; else -> "тип $it" }
    }
}

private fun qualityName(quality: Quality) = when (quality) {
    Quality.UHD -> "4K"
    Quality.FHD -> "1080p"
    Quality.HD -> "720p"
    Quality.SD -> "480p"
    else -> quality.toString()
}

private fun videoEncoders() = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }

private fun encoders(): String = listOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC)
    .flatMap { mime ->
        videoEncoders().filter { codec -> codec.supportedTypes.any { it.equals(mime, true) } }.map { codec ->
            val video = codec.getCapabilitiesForType(mime).videoCapabilities
            "${codec.name}: до ${video.supportedWidths.upper}×${video.supportedHeights.upper}, " +
                "1080p до ${runCatching { video.getSupportedFrameRatesFor(1920, 1080).upper.toInt().toString() }.getOrDefault("—")} кадр/с"
        }
    }.joinToString("\n").ifEmpty { "не найдены" }

private fun tenBitHevcEncoder(): String? = videoEncoders().firstOrNull { codec ->
    codec.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) } &&
        codec.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels.any {
            it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
        }
}?.name

@Composable
internal fun DeviceReportDrawer(onClose: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var report by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        report = withContext(Dispatchers.IO) {
            runCatching { buildDeviceReport(context.applicationContext) }.getOrElse { "Отчёт не собран: ${it.message}" }
        }
    }
    StudioDrawer(uiText(R.string.report_title), onClose, width = 480.dp, footer = {
        if (message.isNotEmpty()) WorkspaceText(message, color = CinemaPalette.Accent)
        WorkspaceAction(uiText(R.string.report_share), Modifier.fillMaxWidth(), active = true, enabled = report != null) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
            runCatching { context.startActivity(Intent.createChooser(send, uiText(R.string.report_title))) }
                .onFailure { message = it.message.orEmpty() }
        }
        WorkspaceAction(uiText(R.string.ai_copy), Modifier.fillMaxWidth(), enabled = report != null) {
            clipboard.setText(AnnotatedString(report.orEmpty()))
            message = uiText(R.string.report_copied)
        }
    }) {
        // The verdict is the last paragraph; show it first on screen.
        val text = report
        if (text == null) WorkspaceText(uiText(R.string.report_reading))
        else {
            WorkspaceText(text.substringAfterLast("\n\n"), color = CinemaPalette.Accent)
            WorkspaceText(text.substringBeforeLast("\n\n"), color = CinemaPalette.Text)
        }
    }
}
