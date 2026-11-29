package com.mallstorm.cinemastudio

import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(UnstableApi::class)
class ExportRangeTest {
    @Test
    fun exportsPartOfTheGapAsACinemaFrameAtTwentyFourFps() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        ProjectStore(context).use { store ->
            val project = store.openControlProject()
            val source = CompositionPlan.from(store, project.id)
            val plan = source.window(5_100_000, 5_500_000)
            val request = RenderFormat(CanvasFormat.CINEMA.size(720), 24, CanvasFormat.CINEMA)
            val profile = AvcExportCapabilities.read().select(request, ExportQuality.STANDARD)
                ?: error("Тестовый кодер не поддерживает профиль")
            val composition = MediaCompositionEngine.build(context, plan, profile.format, null)
            val file = File(context.filesDir, "cinema-gap-test.mp4").apply { delete() }
            val ended = CountDownLatch(1)
            val error = AtomicReference<ExportException>()
            val result = AtomicReference<ExportResult>()
            lateinit var transformer: Transformer
            instrumentation.runOnMainSync {
                val encoder = DefaultEncoderFactory.Builder(context)
                    .setEnableFallback(false)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(profile.bitrate).build())
                    .build()
                transformer = Transformer.Builder(context).setAudioMixerFactory(StudioMixerFactory()).setEncoderFactory(encoder)
                    .setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
                    .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            result.set(exportResult)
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
                assertTrue("Экспорт диапазона не завершился", ended.await(150, TimeUnit.SECONDS))
                error.get()?.let { throw AssertionError("Экспорт диапазона", it) }
                val export = requireNotNull(result.get())
                assertEquals(profile.format.size.width, export.width)
                assertEquals(profile.format.size.height, export.height)
                assertTrue(export.videoFrameCount in 9..10)
                assertTrue(file.length() > 0)
            } finally {
                instrumentation.runOnMainSync { transformer.cancel() }
            }
        }
    }
}
