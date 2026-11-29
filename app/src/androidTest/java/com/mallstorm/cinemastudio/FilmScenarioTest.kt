package com.mallstorm.cinemastudio

import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(UnstableApi::class)
class FilmScenarioTest {
    @Test fun threeTakesGoodMarkColorTitleAndTwoAspectsExportOffline() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val context=instrument.targetContext
        ProjectStore(context).use {store->
            val project=store.create("Приёмка фильма","Фильм")
            val scene=store.addScene(project.id,"Сцена 1")
            val track=store.videoTracks(project.id).first().first
            val takes=(1..3).map {number->
                val reservation=store.reserveTake(project.id,TakeDestination(track),org.json.JSONObject().put("scene",scene.id).put("take",number).toString())
                createTestRecording(context,reservation.file)
                requireNotNull(store.finishTake(reservation).take)
            }
            val third=store.timeline(project.id).first {it.id==takes[2].id}
            store.editClip(third.id,track,20_000_000,0,third.duration)
            val second=store.timeline(project.id).first {it.id==takes[1].id}
            store.editClip(second.id,track,10_000_000,0,second.duration)
            store.saveTakeInfo(takes[1].id,store.takeInfo(takes[1].id).copy(good=true))
            store.setClipParameters(takes[0].id,mapOf("exposure" to .5f,"saturation" to .2f))
            store.createTitle(project.id,"Три дубля",false,25_000_000,5_000_000)
            val plan=CompositionPlan.from(store,project.id)
            assertEquals(30_000_000L,plan.durationUs)
            assertTrue(store.takeInfo(takes[1].id).good)
            assertEquals(scene.id,store.takeInfo(takes[2].id).scene)
            val settings=StudioSettings.prefs(context,project.id)
            listOf(CanvasFormat.WIDE to FrameSize(128,72),CanvasFormat.CINEMA to FrameSize(128,54)).forEach {(aspect,size)->
                val composition=MediaCompositionEngine.build(context,plan,RenderFormat(size,24,aspect),settings)
                val output=File(context.cacheDir,"film-${aspect.name}.mp4").apply {delete()}
                val ended=CountDownLatch(1);val failure=AtomicReference<Throwable>();val result=AtomicReference<ExportResult>()
                lateinit var transformer:Transformer
                instrument.runOnMainSync {
                    transformer=Transformer.Builder(context).setAudioMixerFactory(StudioMixerFactory(settings))
                        .setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
                        .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object:Transformer.Listener {
                            override fun onCompleted(composition:Composition,exportResult:ExportResult){result.set(exportResult);ended.countDown()}
                            override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){failure.set(exportException);ended.countDown()}
                        }).build()
                    transformer.start(composition,output.absolutePath)
                }
                try {
                    assertTrue("Фильм ${aspect.name} не экспортирован",ended.await(240,TimeUnit.SECONDS))
                    failure.get()?.let {throw AssertionError("Экспорт фильма",it)}
                    assertEquals(size.width,result.get().width);assertEquals(size.height,result.get().height)
                    assertTrue(result.get().videoFrameCount in 719..721)
                    assertTrue(output.length()>0)
                } finally {instrument.runOnMainSync {transformer.cancel()};output.delete()}
            }
        }
    }
    @Test fun proxyIsManagedCacheAndExportPlanKeepsOriginalSource()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        ProjectStore(context).use {store->
            val project=store.create("Прокси","Фильм")
            val pending=store.reserveTake(project.id,TakeDestination(store.videoTracks(project.id).first().first))
            createTestRecording(context,pending.file)
            val take=requireNotNull(store.finishTake(pending).take)
            val original=File(take.path).readBytes()
            val proxy=createStudioProxy(context,take.path)
            assertTrue(proxy.length()>0)
            assertTrue(proxy.canonicalPath.startsWith(context.cacheDir.canonicalPath))
            val settings=StudioSettings.prefs(context,project.id)
            settings.edit().putString(proxyKey(take.path),proxy.absolutePath).putBoolean("proxy_enabled",true).commit()
            val export=CompositionPlan.from(store,project.id)
            val preview=previewSources(export,settings)
            assertEquals(proxy.absolutePath,preview.tracks.first {it.kind=="video"}.clips.first().path)
            assertEquals(take.path,export.tracks.first {it.kind=="video"}.clips.first().path)
            assertArrayEquals(original,File(take.path).readBytes())
            proxy.delete()
            assertEquals(export,previewSources(export,settings))
        }
    }
}
