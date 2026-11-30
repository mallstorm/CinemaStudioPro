package com.mallstorm.cinemastudio

import android.content.SharedPreferences
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class CanvasFormat(val label: String, val aspect: Double) {
    WIDE("16:9", 16.0 / 9),
    CINEMA("2,39:1", 1920.0 / 804),
    PORTRAIT("9:16",9.0/16);

    fun size(preset: Int): FrameSize {
        require(preset == 720 || preset == 1080)
        return when (this) {
            WIDE -> FrameSize(preset * 16 / 9, preset)
            PORTRAIT -> FrameSize(preset,preset*16/9)
            CINEMA -> if (preset == 1080) FrameSize(1920, 804) else FrameSize(1280, 536)
        }
    }

    companion object {
        fun from(value: String?) = entries.firstOrNull { it.name == value } ?: WIDE
    }
}

internal data class FrameSize(val width: Int, val height: Int) {
    override fun toString() = "$width × $height"
}

internal data class RenderFormat(
    val size: FrameSize,
    val fps: Int = 30,
    val canvas: CanvasFormat = CanvasFormat.WIDE,
) {
    init { require(size.width >= 2 && size.height >= 2 && fps in setOf(24, 25, 30)) }
}

internal enum class ExportQuality(private val labelKey: String, val bitsPerPixel: Double) {
    STANDARD("standard", .16), HIGH("high", .26);

    val label:String get()=uiText(if(this==STANDARD)R.string.quality_standard else R.string.quality_high)

    fun bitrate(format: RenderFormat): Int =
        (format.size.width * format.size.height * format.fps * bitsPerPixel).roundToInt()
            .coerceIn(1_000_000, 24_000_000)
}

internal data class EncoderChoice(val format: RenderFormat, val bitrate: Int)
internal const val AVC_MIME = "video/avc"

internal class AvcExportCapabilities(private val codecs: List<MediaCodecInfo.VideoCapabilities>) {
    fun select(requested: RenderFormat, quality: ExportQuality): EncoderChoice? {
        val original = requested.size
        val possible = codecs.mapNotNull { codec ->
            val candidates = alignedCandidates(original, codec.widthAlignment, codec.heightAlignment)
            val chosen = candidates.firstOrNull { size ->
                runCatching { codec.areSizeAndRateSupported(size.width, size.height, requested.fps.toDouble()) }
                    .getOrDefault(false)
            } ?: return@mapNotNull null
            val format = requested.copy(size = chosen)
            val bitrate = quality.bitrate(format).coerceIn(codec.bitrateRange.lower, codec.bitrateRange.upper)
            EncoderChoice(format, bitrate)
        }
        return possible.firstOrNull { it.format.size == original } ?: possible.maxByOrNull {
            it.format.size.width.toLong() * it.format.size.height
        }
    }

    companion object {
        fun read(): AvcExportCapabilities {
            val videoCodecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.asSequence()
                .filter { it.isEncoder && it.supportedTypes.any { type -> type.equals(AVC_MIME, true) } }
                .mapNotNull { runCatching { it.getCapabilitiesForType(AVC_MIME).videoCapabilities }.getOrNull() }
                .toList()
            return AvcExportCapabilities(videoCodecs)
        }
    }
}

internal fun alignedCandidates(requested: FrameSize, widthAlignment: Int, heightAlignment: Int): List<FrameSize> {
    require(widthAlignment > 0 && heightAlignment > 0)
    val aspect = requested.width.toDouble() / requested.height
    return buildList {
        add(requested)
        // Stay within the chosen preset and keep the aspect ratio within half a percent.
        val maxHeight = requested.height / heightAlignment * heightAlignment
        val minHeight = (requested.height * .85).toInt()
        if (maxHeight < minHeight) return@buildList
        for (height in maxHeight downTo minHeight step heightAlignment) {
            val width = (height * aspect / widthAlignment).roundToInt() * widthAlignment
            if (width in 2..requested.width && abs(width / height.toDouble() / aspect - 1) <= .005) {
                add(FrameSize(width, height))
            }
        }
    }.distinct()
}

internal fun parseTimelineSeconds(value: String): Long? {
    val decimal = value.trim().replace(',', '.')
    if (!Regex("""[0-9]+(\.[0-9]{1,6})?""").matches(decimal)) return null
    return runCatching { BigDecimal(decimal).movePointRight(6).longValueExact() }.getOrNull()
}

internal fun timelineSeconds(us: Long): String = BigDecimal.valueOf(us, 6).stripTrailingZeros().toPlainString()

internal fun projectFrameRate(settings: SharedPreferences, mode: String): Int {
    val defaultRate = if (mode == "Фильм") 24 else 30
    return settings.getInt("export_fps", defaultRate).takeIf { it in setOf(24, 25, 30) } ?: defaultRate
}

internal fun projectPreviewFormat(settings: SharedPreferences, mode: String): RenderFormat {
    val canvas = CanvasFormat.from(settings.getString("export_canvas", null))
    val fps = projectFrameRate(settings, mode)
    val size = when (canvas) {
        CanvasFormat.WIDE -> FrameSize(960, 540)
        CanvasFormat.CINEMA -> FrameSize(960, 402)
        CanvasFormat.PORTRAIT -> FrameSize(540, 960)
    }
    return RenderFormat(size, fps, canvas)
}
