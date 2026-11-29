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

    @Test fun titlesStayEditableAndUndoKeepsOriginalAssets() {
        ProjectStore(context).use {store->
            val project=store.create("Титры и история","Шоу")
            val id=store.createTitle(project.id,"Первый титр",true,0,9_000_000)
            val first=store.timeline(project.id).single {it.id==id}
            assertEquals(9_000_000L,store.takes(project.id).single {it.id==first.source}.durationUs)
            val original=java.io.File(first.path).readBytes()
            store.createTitle(project.id,"Изменённый титр",false,0,7_000_000,first)
            val second=store.timeline(project.id).single {it.id==id}
            assertNotEquals(first.source,second.source)
            assertEquals("Изменённый титр",org.json.JSONObject(store.takeInfo(second.source).metadata).getString("text"))
            store.undoEdit(project.id)
            assertEquals(first,store.timeline(project.id).single {it.id==id})
            assertArrayEquals(original,java.io.File(first.path).readBytes())
            assertTrue(java.io.File(second.path).exists())
            store.redoEdit(project.id)
            assertEquals(second,store.timeline(project.id).single {it.id==id})
            store.addMarker(project.id,1_000_000,"Синхронизация")
            assertEquals(1_000_000L,store.markers(project.id).single().timeUs)
        }
    }
    @Test fun migrationFromVersionFourPreservesRowsAndCreatesNewTables() {
        val db=android.database.sqlite.SQLiteDatabase.create(null)
        try {
            db.execSQL("CREATE TABLE project(id TEXT PRIMARY KEY,name TEXT,mode TEXT)")
            db.execSQL("CREATE TABLE track(id TEXT PRIMARY KEY,project TEXT,name TEXT,kind TEXT,locked INTEGER DEFAULT 0,placement TEXT DEFAULT 'full')")
            db.execSQL("CREATE TABLE pending_take(id TEXT PRIMARY KEY,project TEXT,path TEXT,videoTrack TEXT,atUs INTEGER)")
            db.execSQL("INSERT INTO project VALUES('p','Старый проект','Фильм')")
            db.execSQL("INSERT INTO track(id,project,name,kind) VALUES('t','p','План','video')")
            ProjectStore(context).use {it.onUpgrade(db,4,7)}
            db.rawQuery("SELECT name FROM project WHERE id='p'",null).use {assertTrue(it.moveToFirst());assertEquals("Старый проект",it.getString(0))}
            db.rawQuery("SELECT hidden,sortIndex FROM track WHERE id='t'",null).use {assertTrue(it.moveToFirst());assertEquals(0,it.getInt(0));assertEquals(0,it.getInt(1))}
            listOf("scene","take_info","studio_setting","export_job","marker","pending_pcm").forEach {table->
                db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?",arrayOf(table)).use {assertTrue(it.moveToFirst())}
            }
        } finally {db.close()}
    }

    @Test fun lutAcceptsIdentityCubeAndRejectsTruncatedOrWrongDomain() {
        val file=java.io.File(context.cacheDir,"identity-test.cube")
        try {
            val rows=buildString {
                append("LUT_3D_SIZE 2\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 1 1 1\n")
                for(b in 0..1)for(g in 0..1)for(r in 0..1)append("$r $g $b\n")
            }
            file.writeText(rows)
            assertEquals(2,readCubeLut(file).getLength(0))
            file.writeText(rows.substringBeforeLast("1 1 1"));file.setLastModified(System.currentTimeMillis()+1000)
            assertThrows(IllegalArgumentException::class.java){readCubeLut(file)}
            file.writeText(rows.replace("DOMAIN_MAX 1 1 1","DOMAIN_MAX 2 2 2"));file.setLastModified(System.currentTimeMillis()+2000)
            assertThrows(IllegalArgumentException::class.java){readCubeLut(file)}
        } finally {file.delete()}
    }

    @Test fun interruptedPcmRestoresWaveHeaderAndPlacesOnlyOnce() {
        ProjectStore(context).use {store->
            val project=store.create("Восстановление озвучки","Шоу")
            val file=store.newTake(project.id).let {java.io.File(it.parentFile,it.nameWithoutExtension+".wav")}
            val pending=store.reservePcm(project.id,file,2_000_000)
            file.writeBytes(ByteArray(44+96000))
            PcmSessions.active.add(pending.id)
            assertEquals(0,store.recoverPcm())
            PcmSessions.active.remove(pending.id)
            assertEquals(1,store.recoverPcm())
            assertEquals(0,store.recoverPcm())
            val clip=store.timeline(project.id).single()
            assertEquals(2_000_000L,clip.start)
            assertEquals(1_000_000L,clip.duration)
            assertEquals("RIFF",file.inputStream().use {val header=ByteArray(4);it.read(header);String(header)})
            assertEquals(1,store.takes(project.id).size)
        }
    }

    @Test fun snappingUsesBothEdgesAndExcludesLinkedPartners() {
        ProjectStore(context).use {store->
            val project=store.create("Магнитные края","Фильм")
            val pending=store.reserveTake(project.id,TakeDestination(store.videoTracks(project.id).first().first))
            createTestRecording(context,pending.file)
            val take=requireNotNull(store.finishTake(pending).take)
            store.addMarker(project.id,12_000_000,"Конец")
            assertEquals(7_000_000L,store.snapPlacement(project.id,7_010_000,5_000_000,30_000_000,take.id,40_000))
            assertEquals(5_985_000L,store.snapTime(project.id,5_985_000,30_000_000,take.id,40_000))
        }
    }

    @Test fun gradeResetAndLutAreOneUndoCommand() {
        ProjectStore(context).use {store->
            val project=store.create("Сброс цвета","Фильм")
            val id=store.createTitle(project.id,"Цвет",false,0,5_000_000)
            val settings=StudioSettings.prefs(context,project.id)
            store.setClipParameters(id,mapOf("exposure" to 1f),"example.cube",true)
            store.setClipParameters(id,mapOf("exposure" to 0f),updateLut=true)
            assertNull(settings.getString("lut_$id",null))
            assertEquals(0f,clipParameter(settings,id,"exposure"),0f)
            store.undoEdit(project.id)
            assertEquals("example.cube",settings.getString("lut_$id",null))
            assertEquals(1f,clipParameter(settings,id,"exposure"),0f)
            store.redoEdit(project.id)
            assertNull(settings.getString("lut_$id",null))
            assertEquals(0f,clipParameter(settings,id,"exposure"),0f)
        }
    }
}
