package com.mallstorm.cinemastudio

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

@androidx.annotation.OptIn(UnstableApi::class)
class LongSyncTest {
    @Test fun tenMinuteExportKeepsFlashAndToneWithinTwoFramesAtBothEnds()=runBlocking {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val context=instrument.targetContext
        val dir=File(context.cacheDir,"sync-10min").apply {mkdirs()}
        val wav=File(dir,"markers.wav")
        val duration=600_000_000L
        val markers=listOf(1_000_000L,599_000_000L)
        RandomAccessFile(wav,"rw").use {output->
            output.setLength(0)
            val count=600*48000*2
            val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()).putInt(count+36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(48000).putInt(96000).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(count)
            output.write(header.array())
            val second=ByteBuffer.allocate(96000).order(ByteOrder.LITTLE_ENDIAN)
            repeat(600){sec->
                second.clear()
                repeat(48000){frame->
                    val signal=if((sec==1||sec==599)&&frame<4000) (sin(2*PI*1000*frame/48000)*24000).toInt() else 0
                    second.putShort(signal.toShort())
                }
                output.write(second.array())
            }
        }
        val flash=File(dir,"flash.png")
        Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888).let {bitmap->
            bitmap.eraseColor(Color.WHITE);flash.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        }
        val plan=CompositionPlan(listOf(
            RenderTrack("flash","graphic",markers.mapIndexed {index,time->RenderClip("f$index",flash.absolutePath,"flash",time,250_000,0)}),
            RenderTrack("sound","audio",listOf(RenderClip("a",wav.absolutePath,"sound",0,duration,0)))
        ))
        val composition=MediaCompositionEngine.build(context,plan,RenderFormat(FrameSize(96,96),24),null)
        val output=File(dir,"result.mp4").apply {delete()}
        val ended=CountDownLatch(1);val failure=AtomicReference<Throwable>();val export=AtomicReference<ExportResult>()
        lateinit var transformer:Transformer
        instrument.runOnMainSync {
            transformer=Transformer.Builder(context).setAudioMixerFactory(StudioMixerFactory())
                .setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
                .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object:Transformer.Listener {
                    override fun onCompleted(composition:Composition,exportResult:ExportResult){export.set(exportResult);ended.countDown()}
                    override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){failure.set(exportException);ended.countDown()}
                }).build()
            transformer.start(composition,output.absolutePath)
        }
        try {
            assertTrue("Экспорт десяти минут превысил 12 минут",ended.await(12,TimeUnit.MINUTES))
            failure.get()?.let {throw AssertionError("Длительный экспорт",it)}
            assertTrue(requireNotNull(export.get()).videoFrameCount in 14399..14401)
            saveNativeEvidence(context,output,"sync-10min-native.mp4")
            val reader=MediaMetadataRetriever()
            try {
                reader.setDataSource(output.absolutePath)
                val tolerance=2_000_000L/24
                markers.forEach {expected->
                    var audioStart:Long?=null
                    decodePcm(output.absolutePath,expected-250_000,expected+250_000){pcm,format,time->
                        val bytes=if(format.encoding==4)4 else 2
                        var frame=0L
                        while(pcm.remaining()>=bytes*format.channels) {
                            var peak=0f
                            repeat(format.channels){peak=max(peak,abs(if(bytes==4)pcm.float else pcm.short/32768f))}
                            val at=time+frame*1_000_000/format.rate
                            if(audioStart==null && peak>.12f && at>=expected-200_000)audioStart=at
                            frame++
                        }
                    }
                    var videoStart:Long?=null
                    val brightness=mutableListOf<String>()
                    for(step in -5..8) {
                        val time=expected+step*1_000_000L/24+5000
                        val bitmap=reader.getFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST) ?: error("Не декодирован кадр")
                        val red=Color.red(bitmap.getPixel(bitmap.width/2,bitmap.height/2))
                        brightness.add("$time=$red")
                        val white=red>200
                        bitmap.recycle()
                        if(white && videoStart==null)videoStart=time
                    }
                    val a=requireNotNull(audioStart){"Нет звукового маркера $expected"}
                    val v=requireNotNull(videoStart){"Нет видеомаркера $expected, audio=$a, pixels=$brightness"}
                    assertTrue("Звук $a, видео $v, маркер $expected",abs(a-v)<=tolerance)
                    assertTrue("Неверное время маркера $v",abs(v-expected)<=tolerance)
                    instrument.sendStatus(2,android.os.Bundle().apply {putString("stream","Sync marker $expected us, audio $a, video $v, delta ${abs(a-v)} us\n")})
                }
            } finally {reader.release()}
        } finally {instrument.runOnMainSync {transformer.cancel()};wav.delete();flash.delete()}
    }
}
