package com.mallstorm.cinemastudio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class RecordingJournalTest {
    @Test
    fun insertsAndEditsLinkedClipsAndSendsConflictToLibrary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ProjectStore(context).use { store ->
            val project = store.create("Проверка журнала", "Фильм")
            val target = store.videoTracks(project.id).first().first
            val saved = store.reserveTake(project.id, TakeDestination(target, 1_000_000))
            createTestRecording(context, saved.file)
            assertEquals(TakePlacement.TIMELINE, store.finishTake(saved).placement)
            assertEquals(saved.id, store.finishTake(saved).take?.id)
            val first = store.timeline(project.id)
            assertEquals(2, first.size)
            assertTrue(first.all { it.start == 1_000_000L && it.linkGroup != null })
            assertEquals(1, first.map { it.linkGroup }.distinct().size)
            assertFalse(first.first { it.id == saved.id }.embeddedAudio)

            val conflict = store.reserveTake(project.id, TakeDestination(target, 2_000_000))
            saved.file.copyTo(conflict.file)
            assertEquals(TakePlacement.TARGET_UNAVAILABLE, store.finishTake(conflict).placement)
            assertEquals(2, store.takes(project.id).size)
            assertEquals(2, store.timeline(project.id).size)
            assertEquals(TakePlacement.TIMELINE, store.placeSavedTake(project.id, conflict.id, TakeDestination(target)))
            assertEquals(4, store.timeline(project.id).size)
            store.deleteClip(conflict.id)
            assertEquals(2, store.timeline(project.id).size)
            assertEquals(2, store.takes(project.id).size)

            store.editClip(saved.id, target, 3_000_000, 0, 2_000_000)
            assertTrue(store.timeline(project.id).all { it.start == 3_000_000L && it.duration == 2_000_000L })
            store.split(saved.id, 4_000_000)
            val split = store.timeline(project.id)
            assertEquals(4, split.size)
            assertEquals(listOf(2, 2), split.groupBy { it.linkGroup }.values.map { it.size })
            store.unlinkClip(saved.id)
            assertEquals(2, store.timeline(project.id).count { it.linkGroup == null })
            store.deleteClip(saved.id)
            assertEquals(3, store.timeline(project.id).size)
            assertEquals(2, store.takes(project.id).size)
        }
    }

    @Test
    fun recoveryRegistersReadableFilesAndDropsEmptyJournalEntries() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ProjectStore(context).use { store ->
            val project = store.create("Проверка восстановления", "Фильм")
            val restored = store.newTake(project.id)
            val empty = store.newTake(project.id).apply { createNewFile() }
            createTestRecording(context, restored)
            listOf(restored, empty).forEach { file ->
                store.writableDatabase.execSQL(
                    "INSERT INTO pending_take(id,project,path) VALUES(?,?,?)",
                    arrayOf(file.nameWithoutExtension, project.id, file.absolutePath),
                )
            }
            val report = store.recoverTakes()
            assertTrue(report.saved >= 1 && report.unreadable >= 1)
            assertEquals(restored.nameWithoutExtension, store.takes(project.id).single().id)
            assertFalse(empty.exists())
            assertTrue(store.timeline(project.id).isEmpty())
            assertEquals(0, store.recoverTakes().saved)
        }
    }

    private fun createTestRecording(context: Context, output: File) {
        val video = MediaExtractor()
        val audio = MediaExtractor()
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            context.assets.openFd("control-project/v1.mp4").use {
                video.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            context.assets.openFd("control-project/a1.m4a").use {
                audio.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            val sources = listOf(video, audio).map { extractor ->
                extractor.selectTrack(0)
                extractor to muxer.addTrack(extractor.getTrackFormat(0))
            }
            muxer.start()
            val data = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            sources.forEach { (extractor, track) ->
                val startUs = extractor.sampleTime.coerceAtMost(0)
                while (extractor.sampleTrackIndex >= 0) {
                    data.clear()
                    val size = extractor.readSampleData(data, 0)
                    if (size < 0) break
                    info.set(0, size, extractor.sampleTime - startUs, extractor.sampleFlags)
                    muxer.writeSampleData(track, data, info)
                    extractor.advance()
                }
            }
            muxer.stop()
        } finally {
            muxer.release()
            video.release()
            audio.release()
        }
    }
}
