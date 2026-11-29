package com.mallstorm.cinemastudio

import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(UnstableApi::class)
class PortraitExportTest {
    @Test fun portraitCanvasCropsFullVideoToMatchCameraGuides() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val context=instrument.targetContext
        ProjectStore(context).use {store->
            val project=store.openControlProject()
            val path=store.timeline(project.id).first {clip->store.tracks(project.id).any {it.id==clip.track&&it.kind=="video"}}.path
            val plan=CompositionPlan(listOf(RenderTrack("v","video",listOf(RenderClip("c",path,"v",0,400_000,0)))))
            val composition=MediaCompositionEngine.build(context,plan,RenderFormat(FrameSize(144,256),24,CanvasFormat.PORTRAIT),null)
            val file=File(context.cacheDir,"portrait-crop.mp4").apply {delete()}
            val ended=CountDownLatch(1);val failure=AtomicReference<Throwable>();val result=AtomicReference<ExportResult>()
            lateinit var transformer:Transformer
            instrument.runOnMainSync {
                transformer=Transformer.Builder(context).setAudioMixerFactory(StudioMixerFactory())
                    .setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
                    .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object:Transformer.Listener {
                        override fun onCompleted(composition:Composition,exportResult:ExportResult){result.set(exportResult);ended.countDown()}
                        override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){failure.set(exportException);ended.countDown()}
                    }).build()
                transformer.start(composition,file.absolutePath)
            }
            try {
                assertTrue(ended.await(120,TimeUnit.SECONDS));failure.get()?.let {throw AssertionError("Вертикальный экспорт",it)}
                assertEquals(FrameSize(144,256),readVideoDisplaySize(file))
                val reader=MediaMetadataRetriever()
                try {
                    reader.setDataSource(file.absolutePath)
                    val raw=requireNotNull(reader.getFrameAtTime(200_000,MediaMetadataRetriever.OPTION_CLOSEST))
                    val rotation=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    val image=if(raw.width==256&&raw.height==144&&rotation%180!=0) {
                        android.graphics.Bitmap.createBitmap(raw,0,0,raw.width,raw.height,android.graphics.Matrix().apply {postRotate(rotation.toFloat())},true).also {if(it!==raw)raw.recycle()}
                    }else raw
                    try {
                        assertEquals(144,image.width);assertEquals(256,image.height)
                        listOf(image.height/10,image.height*9/10).forEach {y->
                            val pixel=image.getPixel(image.width/2,y)
                            assertTrue("Вместо изображения чёрная полоса: $pixel",Color.blue(pixel)>Color.red(pixel)+20)
                        }
                    } finally {image.recycle()}
                } finally {reader.release()}
            } finally {instrument.runOnMainSync {transformer.cancel()};file.delete()}
        }
    }
}
