package com.mallstorm.cinemastudio

import android.os.Build
import android.system.Os
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class StoragePressureTest {
    @Test fun realLowSpaceRejectsRecordingAndImportWithoutDeletingSources() {
        // This intentionally fills only an emulator's disposable app volume.
        assumeTrue(Build.HARDWARE in setOf("ranchu","goldfish"))
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        ProjectStore(context).use {store->
            val project=store.create("Проверка свободного места","Фильм")
            val exported=File(context.filesDir,"exports/pressure-source.mp4").apply {parentFile!!.mkdirs()}
            context.assets.open("control-project/v1.mp4").use {input->exported.outputStream().use {input.copyTo(it)}}
            val original=exported.readBytes()
            val uri=FileProvider.getUriForFile(context,"${context.packageName}.files",exported)
            val available=context.filesDir.usableSpace
            assumeTrue(available in 256L*1024*1024..8L*1024*1024*1024)
            val pressure=File(context.filesDir,"storage-pressure.tmp")
            try {
                RandomAccessFile(pressure,"rw").use {output->Os.posix_fallocate(output.fd,0,available-16L*1024*1024)}
                assertTrue("Давление на хранилище не создано",context.filesDir.usableSpace<100L*1024*1024)
                val track=store.videoTracks(project.id).first().first
                assertThrows(IllegalStateException::class.java){store.reserveTake(project.id,TakeDestination(track))}
                assertThrows(IllegalArgumentException::class.java){store.importMedia(project.id,uri,track,"video")}
                assertTrue(store.takes(project.id).isEmpty())
                assertTrue(store.timeline(project.id).isEmpty())
                assertArrayEquals(original,exported.readBytes())
            } finally {pressure.delete();exported.delete()}
        }
    }
}
