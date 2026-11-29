package com.mallstorm.cinemastudio

import android.graphics.PixelFormat
import android.media.ImageReader
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Size
import androidx.media3.effect.DebugTraceUtil
import androidx.media3.effect.MultipleInputVideoGraph
import androidx.media3.transformer.Composition
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.ProgressHolder
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(UnstableApi::class, ExperimentalApi::class)
class ControlProjectTest {
    @Test
    fun fixtureIsEditableAndExportsAnAudioVideoComposition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = ProjectStore(context)
        val project = store.openControlProject()
        assertEquals(project.id, store.openControlProject().id)
        assertEquals(1, store.projects().count { it.id == project.id })

        val plan = CompositionPlan.from(store, project.id)
        assertEquals(4, plan.tracks.count { it.kind == "video" })
        assertEquals(4, plan.tracks.count { it.kind == "audio" })
        assertEquals(1, plan.tracks.count { it.kind == "graphic" })
        assertEquals(12_000_000L, plan.durationUs)
        assertEquals(8, plan.activeAt(4_500_000L).size)
        assertTrue(plan.activeAt(5_500_000L).isEmpty())
        assertEquals(9, plan.activeAt(8_800_000L).size)
        val foreground = plan.tracks[3].clips.first()
        assertEquals(0f, foreground.opacityAtOffset(0), 0.01f)
        assertEquals(.5f, foreground.opacityAtOffset(325_000), .01f)
        assertEquals(1f, foreground.opacityAtOffset(660_000), .01f)

        val file = File(context.filesDir, "control-project-test.mp4")
        file.delete()
        val composition = MediaCompositionEngine.build(context, plan, 144)
        val error = AtomicReference<Throwable>()
        val ended = CountDownLatch(1)
        lateinit var transformer: Transformer
        instrumentation.runOnMainSync {
            DebugTraceUtil.enableTracing = true
            transformer = Transformer.Builder(context).setAudioMixerFactory(StudioMixerFactory())
                .setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
                .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        ended.countDown()
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        error.set(exportException)
                        ended.countDown()
                    }
                }).build()
            transformer.start(composition, file.absolutePath)
        }
        try {
            val progress = ProgressHolder()
            var previous = -1
            for (check in 0 until 40) {
                if (ended.await(5, TimeUnit.SECONDS)) break
                instrumentation.runOnMainSync {
                    if (ended.count == 0L) return@runOnMainSync
                    val status = transformer.getProgress(progress)
                    if (status == Transformer.PROGRESS_STATE_AVAILABLE && progress.progress != previous) {
                        previous = progress.progress
                        instrumentation.sendStatus(2, Bundle().apply { putString("stream", "Export $previous%\n") })
                    }
                }
            }
            assertTrue("Экспорт просрочен. ${DebugTraceUtil.generateTraceSummary()}", ended.count == 0L)
            error.get()?.let { throw AssertionError("Сбой композиции", it) }
            assertTrue(file.length() > 0)
            saveNativeEvidence(context,file,"control-project-native.mp4")
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
                val video = formats.single { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                assertEquals(256, video.getInteger(MediaFormat.KEY_WIDTH))
                assertEquals(144, video.getInteger(MediaFormat.KEY_HEIGHT))
                assertTrue(video.getLong(MediaFormat.KEY_DURATION) in 11_900_000L..12_100_000L)
                assertTrue(formats.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true })
            } finally {
                extractor.release()
            }
        } finally {
            instrumentation.runOnMainSync { transformer.cancel() }
            store.close()
        }
    }

    @Test
    fun fixturePreviewShowsFourLayersAtTheSameTime() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = ProjectStore(context)
        val project = store.openControlProject()
        val plan = CompositionPlan.from(store, project.id)
        val reader = ImageReader.newInstance(256, 144, PixelFormat.RGBA_8888, 3)
        val frames = HandlerThread("ControlPreviewFrames").apply { start() }
        val rendered = CountDownLatch(1)
        val error = AtomicReference<Throwable>()
        val composition = MediaCompositionEngine.build(context, plan, 144)
        lateinit var player: CompositionPlayer
        reader.setOnImageAvailableListener({ source ->
            source.acquireLatestImage()?.use { frame ->
                val plane = frame.planes.first()
                fun channel(x: Int, y: Int, component: Int): Int =
                    plane.buffer.get(y * plane.rowStride + x * plane.pixelStride + component).toInt() and 255
                val base = channel(32, 91, 2) > channel(32, 91, 0) + 25
                val upperLeft = channel(25, 18, 1) > channel(25, 18, 0) + 25
                val upperRight = channel(219, 18, 0) > channel(219, 18, 1) + 25
                val lowerRight = channel(219, 115, 2) > channel(219, 115, 1) + 25
                if (base && upperLeft && upperRight && lowerRight) rendered.countDown()
            }
        }, Handler(frames.looper))
        instrumentation.runOnMainSync {
            player = CompositionPlayer.Builder(context).setAudioMixerFactory(StudioMixerFactory()).setVideoGraphFactory(MultipleInputVideoGraph.Factory()).build()
            player.addListener(object : Player.Listener {
                override fun onPlayerError(failure: PlaybackException) {
                    error.set(failure)
                    rendered.countDown()
                }
            })
            player.setVideoSurface(reader.surface, Size(256, 144))
            player.setComposition(composition, 4300)
            player.prepare()
            player.play()
        }
        try {
            assertTrue("Предпросмотр не отдал кадр с четырьмя слоями", rendered.await(90, TimeUnit.SECONDS))
            error.get()?.let { throw AssertionError("Сбой предпросмотра", it) }
        } finally {
            instrumentation.runOnMainSync { player.release() }
            reader.close()
            frames.quitSafely()
            store.close()
        }
    }

}
