package com.mallstorm.cinemastudio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(UnstableApi::class)
class StudioFeaturesTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun limiterPreservesStereoBalanceAndPreventsOverload() {
        val processor=MasterAudio("test",1f,true)
        val outputFormat=processor.configure(AudioProcessor.AudioFormat(48000,2,C.ENCODING_PCM_FLOAT))
        assertEquals(C.ENCODING_PCM_16BIT,outputFormat.encoding)
        processor.flush()
        val input=ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder())
        input.putFloat(1.6f).putFloat(.8f).putFloat(-1.6f).putFloat(-.8f).flip()
        processor.queueInput(input)
        val output=processor.output.order(ByteOrder.nativeOrder())
        val left=output.short/32768f;val right=output.short/32768f
        assertEquals(.98f,left,.001f);assertEquals(left/2,right,.001f)
        assertTrue(output.short<0);assertTrue(output.short<0)
        assertTrue(MasterMeters.read("test").limited)
        processor.reset()
    }
    @Test fun parametersAndRowsUndoAtomicallyAndLocksRejectChange() {
        ProjectStore(context).use {store->
            val project=store.create("Параметры транзакции","Фильм")
            val pending=store.reserveTake(project.id,TakeDestination(store.videoTracks(project.id).first().first))
            createTestRecording(context,pending.file)
            val take=requireNotNull(store.finishTake(pending).take)
            val settings=StudioSettings.prefs(context,project.id)
            store.setClipParameters(take.id,mapOf("exposure" to 1.25f,"scale" to .5f,"clipGain" to .7f))
            assertEquals(1.25f,clipParameter(settings,take.id,"exposure"),.0001f)
            store.undoEdit(project.id)
            assertEquals(0f,clipParameter(settings,take.id,"exposure"),.0001f)
            assertEquals(1f,clipParameter(settings,take.id,"scale"),.0001f)
            store.redoEdit(project.id)
            assertEquals(.5f,clipParameter(settings,take.id,"scale"),.0001f)
            val track=store.timeline(project.id).first {it.id==take.id}.track
            store.lockTrack(track,true)
            assertThrows(IllegalArgumentException::class.java) {store.setClipParameters(take.id,mapOf("scale" to 2f))}
            assertEquals(.5f,clipParameter(settings,take.id,"scale"),.0001f)
            store.lockTrack(track,false)
            store.setProjectMode(project.id,"Шоу")
            assertEquals(2,store.timeline(project.id).size)
            val scene=store.addScene(project.id,"Сегмент")
            store.saveTakeInfo(take.id,TakeInfo(scene.id,2,true,"{}"))
            assertEquals(scene.id,store.takeInfo(take.id).scene)
            assertTrue(store.takeInfo(take.id).good)
        }
    }
    @Test fun fractionalFrameClockDoesNotAccumulateRoundingError() {
        val rate=FrameRate(24000,1001)
        assertEquals(600_016_083L,rate.frameUs(14386))
        assertEquals(14386L,rate.frameAt(rate.frameUs(14386)+1))
    }

    @Test fun floatMixerLimitsSummedTracksAfterRestoringHeadroom() {
        val mixer=StudioMixerFactory().create()
        val format=AudioProcessor.AudioFormat(48000,1,C.ENCODING_PCM_16BIT)
        mixer.configure(format,100,0)
        mixer.setEndTimeUs(1000)
        repeat(4) {
            val source=mixer.addSource(format,0)
            val input=ByteBuffer.allocateDirect(96).order(ByteOrder.nativeOrder())
            repeat(48){input.putShort((.8f/MIX_HEADROOM*32767).toInt().toShort())};input.flip()
            mixer.queueInput(source,input)
        }
        val output=mixer.output.order(ByteOrder.nativeOrder())
        assertTrue(output.hasRemaining())
        assertEquals(.98f,output.short/32768f,.002f)
        mixer.reset()
    }
    @Test fun abandonedExportCleanupNeverDeletesSourceFiles() {
        ProjectStore(context).use {store->
            val project=store.create("Экспортный журнал","Фильм")
            val temporary=java.io.File(context.cacheDir,"interrupted-test.mp4").apply {writeText("partial")}
            val id=store.beginExportJob(project.id,temporary)
            val source=java.io.File(context.filesDir,"keep-source.bin").apply {writeText("source")}
            store.beginExportJob(project.id,source)
            assertEquals(2,store.recoverExportJobs())
            assertFalse(temporary.exists());assertTrue(source.exists())
            assertEquals("interrupted",store.exportJobs(project.id).single {it.id==id}.state)
            assertEquals(0,store.recoverExportJobs())
            source.delete()
        }
    }
}
