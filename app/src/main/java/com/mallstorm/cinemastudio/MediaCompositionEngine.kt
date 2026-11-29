package com.mallstorm.cinemastudio

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.util.Size
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.roundToInt

internal const val EXPORT_SAMPLE_TIMEOUT_MS = 90_000L

@androidx.annotation.OptIn(UnstableApi::class)
object MediaCompositionEngine {
    fun build(
        context: Context,
        plan: CompositionPlan,
        height: Int,
        settings: SharedPreferences? = null,
    ): Composition = build(context, plan, RenderFormat(FrameSize(height * 16 / 9, height)), settings)

    internal fun build(context: Context, plan: CompositionPlan, format: RenderFormat, settings: SharedPreferences?): Composition {
        require(plan.durationUs > 0) { "Добавьте материалы на шкалу" }
        val tracks=plan.tracks.filter {it.clips.isNotEmpty()}.map {track->
            track.copy(clips=track.clips.map {clip->if(settings==null) clip else clip.copy(
                scale=clipParameter(settings,clip.id,"scale").coerceIn(.1f,4f),
                x=clipParameter(settings,clip.id,"x").coerceIn(-1f,1f),y=clipParameter(settings,clip.id,"y").coerceIn(-1f,1f),
                rotation=clipParameter(settings,clip.id,"rotation").coerceIn(-180f,180f),
                opacity=clipParameter(settings,clip.id,"opacity").coerceIn(0f,1f),
                gain=clipParameter(settings,clip.id,"clipGain").coerceIn(0f,2f))})
        }
        val visual=tracks.filter {it.kind!="audio" && it.visible}.asReversed()

        val duration = plan.durationUs
        val canvas = Size(format.size.width, format.size.height)
        val hasAudio = mutableMapOf<String, Boolean>()
        val solo = tracks.any { settings?.getBoolean("solo_${it.id}", false) == true &&
            !settings.getBoolean("mute_${it.id}", false) && (it.kind == "audio" ||
            it.kind == "video" && it.clips.any { clip -> clip.embeddedAudio && hasAudio.getOrPut(clip.path) { hasSound(clip.path) } }) }

        // The transparent first sequence establishes project time, including empty intervals.
        val transparent = transparentFrame(context)
        val blank = { durationUs: Long -> imageItem(transparent, durationUs, format.fps, emptyList()) }
        val clockFrame = if (visual.isEmpty()) {
            val presentation = Presentation.createForWidthAndHeight(
                canvas.width, canvas.height, Presentation.LAYOUT_SCALE_TO_FIT,
            )
            imageItem(transparent, duration, format.fps, listOf(presentation))
        } else blank(duration)
        val clock = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
            .addItem(clockFrame)
            .build()
        val visuals = visual.map { track ->
            val scale = track.placement.scale
            val layerWidth = (canvas.width * scale / 2).roundToInt() * 2
            val layerHeight = (canvas.height * scale / 2).roundToInt() * 2
            val layout = if (format.canvas == CanvasFormat.CINEMA && track.kind == "video" &&
                track.placement == FramePlacement.FULL) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                else Presentation.LAYOUT_SCALE_TO_FIT
            val fit = Presentation.createForWidthAndHeight(layerWidth, layerHeight, layout)
            sequence(track, duration, C.TRACK_TYPE_VIDEO, blank) { clip ->
                val color=settings?.let {clipColorEffects(it,clip.id)} ?: emptyList()
                if (track.kind == "graphic") imageItem(File(clip.path), clip.durationUs, format.fps, color + fit)
                else mediaItem(clip, audioOnly = false, effects = Effects(emptyList(), color + fit))
            }
        }
        val audios = tracks.mapNotNull { track ->
            if (track.kind == "graphic" || settings?.getBoolean("mute_${track.id}", false) == true ||
                (solo && settings?.getBoolean("solo_${track.id}", false) != true)) return@mapNotNull null
            val playing = track.clips.filter {
                track.kind == "audio" || (it.embeddedAudio && hasAudio.getOrPut(it.path) { hasSound(it.path) })
            }
            if (playing.isEmpty()) return@mapNotNull null
            val gain = settings?.getFloat("gain_${track.id}", 1f)?.coerceIn(0f, 2f) ?: 1f
            sequence(track.copy(clips = playing), duration, C.TRACK_TYPE_AUDIO) { clip ->
                val audio = listOf(ClipAudioEnvelope(clip, gain*clip.gain))
                mediaItem(clip, audioOnly = true, effects = Effects(audio, emptyList()))
            }
        }
        val audioSequences = audios.ifEmpty {
            listOf(EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO)).addGap(duration).build())
        }
        val composition = Composition.Builder(listOf(clock) + visuals + audioSequences)
        if (visual.isNotEmpty()) composition.setVideoCompositorSettings(StudioCompositor(canvas, visual))
        composition.setEffects(Effects(listOf(MasterAudio(StudioSettings.projectKey(settings),
            settings?.getFloat("master_gain",1f)?.coerceIn(0f,2f) ?: 1f,
            settings?.getBoolean("master_limiter",true) ?: true)),emptyList()))
        return composition.build()
    }

    private fun sequence(
        track: RenderTrack,
        duration: Long,
        trackType: Int,
        visualGap: ((Long) -> EditedMediaItem)? = null,
        item: (RenderClip) -> EditedMediaItem,
    ): EditedMediaItemSequence {
        val builder = EditedMediaItemSequence.Builder(setOf(trackType))
        fun gap(length: Long) {
            if (visualGap == null) builder.addGap(length) else builder.addItem(visualGap(length))
        }

        var end = 0L
        track.clips.sortedBy { it.startUs }.forEach { clip ->
            require(clip.startUs >= end) { "Дорожка содержит пересечение клипов: ${track.id}" }
            if (clip.startUs > end) gap(clip.startUs - end)
            builder.addItem(item(clip))
            end = clip.endUs
        }
        if (end < duration) gap(duration - end)
        return builder.build()
    }

    private fun imageItem(file: File, durationUs: Long, fps: Int, effects: List<Effect>): EditedMediaItem {
        val media = MediaItem.Builder().setUri(Uri.fromFile(file))
            .setImageDurationMs(((durationUs - 1) / 1000 + 1))
            .build()
        return EditedMediaItem.Builder(media).setDurationUs(durationUs).setFrameRate(fps)
            .setEffects(Effects(emptyList(), effects)).build()
    }

    private fun mediaItem(clip: RenderClip, audioOnly: Boolean, effects: Effects): EditedMediaItem {
        val end = clip.sourceOffsetUs + clip.durationUs
        val media = MediaItem.Builder().setUri(Uri.fromFile(File(clip.path)))
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionUs(clip.sourceOffsetUs).setEndPositionUs(end).build())
            .build()
        return EditedMediaItem.Builder(media).setDurationUs(end)
            .setRemoveVideo(audioOnly).setRemoveAudio(!audioOnly)
            .setEffects(effects).build()
    }

    @Synchronized
    private fun transparentFrame(context: Context): File {
        val image = File(context.cacheDir, "timeline-clock.png")
        if (image.isFile && image.length() > 0) return image
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val temporary = File.createTempFile("timeline-clock-", ".png", context.cacheDir)
        try {
            temporary.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(temporary.renameTo(image)) { "Не удалось собрать фон проекта" }
            return image
        } finally {
            bitmap.recycle()
            temporary.delete()
        }
    }

    private fun hasSound(path: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(path)
            (0 until extractor.trackCount).any { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } finally {
            extractor.release()
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class StudioCompositor(
    private val canvas: Size,
    private val layers: List<RenderTrack>,
) : VideoCompositorSettings {
    override fun getOutputSize(inputSizes: List<Size>) = canvas

    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
        val layer = layers.getOrNull(inputId - 1)
        val clip = layer?.clips?.firstOrNull { it.contains(presentationTimeUs) }
        val alpha=clip?.let {it.opacityAtOffset(presentationTimeUs-it.startUs)*it.opacity} ?: 0f
        val placement = layer?.placement ?: FramePlacement.FULL
        return StaticOverlaySettings.Builder()
            .setAlphaScale(alpha)
            .setScale(clip?.scale ?: 1f,clip?.scale ?: 1f)
            .setRotationDegrees(clip?.rotation ?: 0f)
            .setBackgroundFrameAnchor((placement.x+(clip?.x ?: 0f)).coerceIn(-1f,1f),(placement.y+(clip?.y ?: 0f)).coerceIn(-1f,1f))
            .build()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun colorEffects(brightness: Float, contrast: Float, saturation: Float): List<Effect> = buildList {
    if (brightness != 0f) add(Brightness(brightness.coerceIn(-1f, 1f)))
    if (contrast != 0f) add(Contrast(contrast.coerceIn(-1f, 1f)))
    if (saturation != 0f) add(HslAdjustment.Builder().adjustSaturation(saturation.coerceIn(-1f, 1f) * 100f).build())
}

@androidx.annotation.OptIn(UnstableApi::class)
private class ClipAudioEnvelope(private val clip: RenderClip, private val gain: Float) : BaseAudioProcessor() {
    private var streamOffsetUs = 0L
    private var frames = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding !in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate,inputAudioFormat.channelCount,C.ENCODING_PCM_FLOAT)
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        streamOffsetUs = streamMetadata.positionOffsetUs
        frames = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val output = replaceOutputBuffer(inputBuffer.remaining()/inputAudioFormat.bytesPerFrame*inputAudioFormat.channelCount*4)
        while (inputBuffer.remaining() >= inputAudioFormat.bytesPerFrame) {
            val position = streamOffsetUs + frames * 1_000_000L / inputAudioFormat.sampleRate
            val level = clip.opacityAtOffset(position) * gain
            repeat(inputAudioFormat.channelCount) {
                val sample=if(inputAudioFormat.encoding==C.ENCODING_PCM_16BIT) inputBuffer.short/32768f else inputBuffer.float
                output.putFloat(sample*level)
            }
            frames++
        }
        output.flip()
    }
}
