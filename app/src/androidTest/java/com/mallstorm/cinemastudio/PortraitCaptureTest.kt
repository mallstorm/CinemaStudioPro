package com.mallstorm.cinemastudio

import android.Manifest
import android.content.Intent
import android.media.MediaMetadataRetriever
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test

class PortraitCaptureTest {
    @Test fun portraitCaptureKeepsRecordButtonVisibleAndSavesAnUprightVideo() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val context=instrument.targetContext
        val device=UiDevice.getInstance(instrument)
        instrument.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.CAMERA)
        instrument.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.RECORD_AUDIO)
        ProjectStore(context).use {store->
            val project=store.create("Вертикальная съёмка","Фильм")
            StudioSettings.prefs(context,project.id).edit().putBoolean("capture_portrait",true).putString("export_canvas","PORTRAIT").commit()
            context.getSharedPreferences("workspace",0).edit().putString("project",project.id).commit()
            ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).use {
                requireNotNull(device.wait(Until.findObject(By.text("Снять")),20_000)).click()
                val start=requireNotNull(device.wait(Until.findObject(By.desc("Начать запись").enabled(true)),30_000))
                assertTrue(device.displayHeight>device.displayWidth)
                assertTrue(start.visibleBounds.width()>=50)
                assertTrue(start.visibleBounds.left>=0 && start.visibleBounds.right<=device.displayWidth)
                start.click()
                val stop=requireNotNull(device.wait(Until.findObject(By.desc("Остановить запись")),20_000))
                Thread.sleep(2000);stop.click()
                val deadline=System.nanoTime()+30_000_000_000L
                while(store.takes(project.id).isEmpty() && System.nanoTime()<deadline)Thread.sleep(100)
                val take=store.takes(project.id).single()
                val reader=MediaMetadataRetriever()
                try {
                    reader.setDataSource(take.path)
                    val width=requireNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)).toInt()
                    val height=requireNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)).toInt()
                    val rotation=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    assertTrue("Размер $width x $height, rotation $rotation",if(rotation%180==0)height>width else width>height)
                } finally {reader.release()}
            }
        }
    }
}
