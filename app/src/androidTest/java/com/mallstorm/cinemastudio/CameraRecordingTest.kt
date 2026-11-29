package com.mallstorm.cinemastudio

import android.Manifest
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ActivityScenario
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test

@androidx.test.filters.SdkSuppress(minSdkVersion = 28)
class CameraRecordingTest {
    @Test
    fun recordButtonOffersSilentCaptureAndRequestsAudioAtThePointOfUse() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        ProjectStore(context).use { store ->
            val project = store.create("Проверка кнопки REC", "Фильм")
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).use {
            button(device, "Снять").click()
            startRecording(device)
            val deny = requireNotNull(device.wait(Until.findObject(
                By.res("com.android.permissioncontroller", "permission_deny_button")), 10_000)) {
                "Нажатие REC не запросило микрофон"
            }
            deny.click()
            button(device, "Записать без звука").click()
            stopRecording(device)
            val silent = awaitTake(store, project.id, 1)
            assertFalse(hasAudio(silent.path))
            assertEquals(1, store.timeline(project.id).size)

            button(device, "Снять").click()
            startRecording(device)
            val allow = requireNotNull(device.wait(Until.findObject(
                By.res("com.android.permissioncontroller", "permission_allow_foreground_only_button")), 10_000)) {
                "Повторное нажатие REC не запросило микрофон"
            }
            allow.click()
            stopRecording(device)
            val voiced = awaitTake(store, project.id, 2)
            assertTrue(hasAudio(voiced.path))
            val linked = store.timeline(project.id).filter { it.source == voiced.id }
            assertEquals(2, linked.size)
            assertTrue(linked.all { it.linkGroup != null })
            }
        }
        device.pressHome()
    }

    private fun button(device: UiDevice, text: String): UiObject2 =
        requireNotNull(device.wait(Until.findObject(By.text(text)), 20_000)) { "Нет кнопки $text" }

    private fun startRecording(device: UiDevice) {
        val deadline=System.nanoTime()+30_000_000_000L
        while(System.nanoTime()<deadline) {
            try {
                val button=device.findObject(By.desc("Начать запись").enabled(true))
                if(button!=null && button.isEnabled){button.click();return}
            }catch(_:androidx.test.uiautomator.StaleObjectException){ /* Reacquire a node after a Compose update. */ }
            Thread.sleep(100)
        }
        error("REC недоступна после подключения камеры")
    }

    private fun stopRecording(device: UiDevice) {
        val stop = requireNotNull(device.wait(Until.findObject(By.desc("Остановить запись")), 20_000)) {
            "Запись не началась"
        }
        Thread.sleep(2_000)
        stop.click()
    }

    private fun awaitTake(store: ProjectStore, project: String, count: Int): Take {
        val deadline = System.nanoTime() + 25_000_000_000L
        while (System.nanoTime() < deadline) {
            val takes = store.takes(project)
            if (takes.size == count) return takes.first()
            Thread.sleep(100)
        }
        error("Записанный дубль не появился в проекте")
    }

    private fun hasAudio(path: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(path)
            assertTrue((0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            })
            (0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } finally {
            extractor.release()
        }
    }
}
