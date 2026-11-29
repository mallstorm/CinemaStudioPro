package com.mallstorm.cinemastudio

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(UnstableApi::class)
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
        val composition = MediaCompositionEngine.build(context, plan, 540)
        val error = AtomicReference<Throwable>()
        val ended = CountDownLatch(1)
        lateinit var transformer: Transformer
        instrumentation.runOnMainSync {
            transformer = Transformer.Builder(context)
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
            assertTrue("Экспорт просрочен", ended.await(220, TimeUnit.SECONDS))
            error.get()?.let { throw AssertionError("Сбой композиции", it) }
            assertTrue(file.length() > 0)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
                val video = formats.single { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                assertEquals(960, video.getInteger(MediaFormat.KEY_WIDTH))
                assertEquals(540, video.getInteger(MediaFormat.KEY_HEIGHT))
                assertTrue(formats.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true })
            } finally {
                extractor.release()
            }
        } finally {
            instrumentation.runOnMainSync { transformer.cancel() }
            store.close()
        }
    }
}
