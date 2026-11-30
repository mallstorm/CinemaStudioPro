package com.mallstorm.cinemastudio

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Test

/** Captures every workspace so the layout can be compared with the reference artboard. */
@SdkSuppress(minSdkVersion = 29)
class UiScreenshotTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrument)

    @Test fun captureWorkspaces() {
        val context = instrument.targetContext
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).forEach {
            instrument.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        ProjectStore(context).use { store ->
            val project = store.openControlProject()
            context.getSharedPreferences("workspace", 0).edit().putString("project", project.id).commit()
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).use {
                shot("01-projects")
                tap(By.text("CAM"))
                requireNotNull(device.wait(Until.findObject(By.desc("Начать запись").enabled(true)), 30_000))
                shot("02-camera", 3500)
                tap(By.desc("Кадр и направляющие"))
                shot("03-camera-guides")
                tap(By.desc("Закрыть"))
                tap(By.desc("Параметры записи"))
                shot("04-camera-options")
                tap(By.desc("Закрыть"))
                tap(By.desc("Начать запись"))
                requireNotNull(device.wait(Until.findObject(By.desc("Остановить запись")), 20_000))
                shot("05-camera-rec", 2500)
                tap(By.desc("Остановить запись"))
                requireNotNull(device.wait(Until.findObject(By.text("Шкала времени")), 40_000))
                shot("06-editor", 12_000)
                tap(By.text("ЗВУК")); shot("07-sound")
                tap(By.text("ЛАБОРАТОРИЯ")); shot("08-laboratory", 3000)
                tap(By.text("СВЕТ")); shot("09-light")
                tap(By.text("ЭКСПОРТ")); shot("10-export", 3000)
                tap(By.desc("Медиатека")); shot("11-media", 3000)
                tap(By.desc("Настройки")); shot("12-settings")
            }
        }
    }

    @Test fun capturePortraitCamera() {
        val context = instrument.targetContext
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).forEach {
            instrument.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        ProjectStore(context).use { store ->
            val project = store.openControlProject()
            context.getSharedPreferences("workspace", 0).edit().putString("project", project.id).commit()
            val settings = StudioSettings.prefs(context, project.id)
            val previousCanvas = settings.getString("export_canvas", null)
            settings.edit().putBoolean("capture_portrait", true)
                .putString("export_canvas", CanvasFormat.PORTRAIT.name).commit()
            try {
                ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).use {
                    tap(By.text("CAM"))
                    requireNotNull(device.wait(Until.findObject(By.desc("Начать запись").enabled(true)), 30_000))
                    shot("13-camera-portrait", 3500)
                    // Every section tab must remain reachable in the narrow layout.
                    listOf("CAM", "МОНТАЖ", "ЗВУК", "ЛАБОРАТОРИЯ", "СВЕТ", "ЭКСПОРТ").forEach { label ->
                        val tab = requireNotNull(device.wait(Until.findObject(By.text(label)), 5_000)) { label }
                        check(tab.visibleBounds.right <= device.displayWidth && tab.visibleBounds.left >= 0) { label }
                    }
                }
            } finally {
                settings.edit().putBoolean("capture_portrait", false)
                    .putString("export_canvas", previousCanvas).commit()
            }
        }
    }

    @Test fun timelineFilmstripDecodesVideoAndStillSources() {
        val context = instrument.targetContext
        ProjectStore(context).use { store ->
            val project = store.openControlProject()
            val paths = store.timeline(project.id).map { it.path }.distinct()
            val video = paths.first { it.endsWith(".mp4") }
            val frames = MediaCache.filmstrip(context, video)
            check(frames.size == 12) { "Кадров видео: ${frames.size}" }
            check(frames.all { it.width == 160 && it.height > 0 })
            check(MediaCache.filmstrip(context, paths.first { it.endsWith(".png") }).size == 1)
        }
    }

    private fun tap(selector: androidx.test.uiautomator.BySelector) {
        requireNotNull(device.wait(Until.findObject(selector), 20_000)) { "Нет элемента $selector" }.click()
    }

    private fun shot(name: String, settle: Long = 1500) {
        Thread.sleep(settle)
        val bitmap = requireNotNull(instrument.uiAutomation.takeScreenshot())
        val resolver = instrument.targetContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "$name.png")
            put(MediaStore.Downloads.MIME_TYPE, "image/png")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/CinemaShots")
        }
        check(Build.VERSION.SDK_INT >= 29)
        val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        requireNotNull(resolver.openOutputStream(uri)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
