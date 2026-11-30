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
                tap(By.descStartsWith("Удалить проект "))
                requireNotNull(device.wait(Until.findObject(By.text("Удалить")), 5_000))
                shot("01b-project-delete")
                tap(By.text("Отмена"))
                tap(By.text("CAM"))
                requireNotNull(device.wait(Until.findObject(By.desc("Начать запись").enabled(true)), 30_000))
                shot("02-camera", 3500)
                tap(By.desc("Кадр и направляющие"))
                shot("03-camera-guides")
                tap(By.desc("Закрыть"))
                tap(By.desc("Параметры записи"))
                shot("04-camera-options")
                tap(By.text("Звук"))
                shot("04b-camera-sound")
                tap(By.desc("Закрыть"))
                tap(By.desc("Начать запись"))
                requireNotNull(device.wait(Until.findObject(By.desc("Остановить запись")), 20_000))
                shot("05-camera-rec", 2500)
                tap(By.desc("Остановить запись"))
                requireNotNull(device.wait(Until.findObject(By.text("Шкала времени")), 40_000))
                shot("06-editor", 12_000)
                // The take recorded above arrives selected; drawers are checked from the idle wheel.
                tap(By.text("✕"))
                tap(By.text("Слой")); shot("06b-layer-drawer")
                tap(By.desc("Закрыть"))
                tap(By.text("Ещё")); shot("06c-more-drawer")
                tap(By.desc("Закрыть"))
                tap(By.desc("Настройки звука")); shot("06d-mixer-drawer")
                tap(By.desc("Закрыть"))
                tap(By.text("Шкала времени")); shot("06e-timeline-folded", 3000)
                tap(By.text("Шкала времени"))
                tap(By.text("Звук")); shot("07-sound", 4000)
                tap(By.text("Цвет")); shot("08-color-looks", 4000)
                tap(By.text("Каталог")); shot("08c-all-looks", 2500)
                tap(By.desc("Закрыть"))
                tap(By.text("ИИ-цвет")); shot("08d-ai-color", 2500)
                tap(By.desc("Закрыть"))
                tap(By.text("Коррекция")); shot("08b-color-adjust", 2000)
                tap(By.text("CAM"))
                tap(By.desc("Параметры записи"))
                tap(By.text("Схема света")); shot("09-light")
                tap(By.text("ЭКСПОРТ")); shot("10-export", 3000)
                tap(By.desc("Медиатека")); shot("11-media", 3000)
                tap(By.desc("Настройки")); shot("12-settings")
                tap(By.text("Отчёт о телефоне"))
                requireNotNull(device.wait(Until.findObject(By.textStartsWith("ИТОГ HDR")), 20_000))
                shot("12b-device-report")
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
                    listOf("CAM", "МОНТАЖ", "ЭКСПОРТ").forEach { label ->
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

    /** The four-layer project must render and play inside the real editor layout. */
    @Test fun editorPreviewRendersAndPlays() = onControlProject(4_300_000L) { _, _ ->
        tap(By.text("МОНТАЖ"))
        requireNotNull(device.wait(Until.findObject(By.text("Воспроизвести проект")), 30_000))
        Thread.sleep(15_000)
        shot("14-preview-paused", 0)
        assertNoPlaybackError()
        val still = picture(.34f, .56f, .17f, .46f)
        check(still.brightness > 12) { "Чёрное превью проекта: ${still.brightness}" }
        tap(By.text("Воспроизвести проект"))
        Thread.sleep(5_000)
        shot("15-preview-playing", 0)
        assertNoPlaybackError()
        device.findObject(By.text("Пауза"))?.click()
        // The wheel switches to clip actions once a clip is selected.
        requireNotNull(device.findObject(By.text("Слой")))
        tap(By.text("Видео · Fade"))
        requireNotNull(device.wait(Until.findObject(By.text("Разрез")), 10_000))
        requireNotNull(device.findObject(By.text("Фильтр")))
        shot("18-wheel-clip", 4_000)
        tap(By.text("Клип"))
        shot("18b-clip-drawer", 2_000)
        tap(By.desc("Закрыть"))
        tap(By.text("✕"))
        requireNotNull(device.wait(Until.findObject(By.text("Слой")), 10_000))
        shot("19-wheel-idle", 4_000)
        assertNoPlaybackError()
    }

    /** A look picked on a paused clip must change the visible frame, and "До" must restore it. */
    @Test fun looksReachThePausedPreview() = onControlProject(0L) { store, project ->
        val ids = store.timeline(project.id).map { it.id }
        val settings = StudioSettings.prefs(instrument.targetContext, project.id)
        try {
            tap(By.text("МОНТАЖ"))
            tap(By.text("Цвет"))
            requireNotNull(device.wait(Until.findObject(By.text("Фильтры")), 20_000))
            Thread.sleep(6_000)
            val original = picture(.50f, .72f)
            check(original.colourfulness > 20) { "Нет исходного кадра: $original" }
            tap(By.text("Нуар"))
            Thread.sleep(5_000)
            shot("16-look-noir", 0)
            val noir = picture(.50f, .72f)
            check(noir.brightness > 12 && noir.colourfulness < 8) { "Фильтр не виден на паузе: $original -> $noir" }
            tap(By.text("До"))
            Thread.sleep(5_000)
            val before = picture(.50f, .72f)
            check(before.colourfulness > 20) { "«До» не вернуло исходник: $before" }
            tap(By.text("После"))
            tap(By.text("Комикс"))
            shot("17-look-comic", 5_000)
            val comic = picture(.50f, .72f)
            check(comic.brightness > 12 && comic.colourfulness > 20) { "Комикс не отрисован: $comic" }
        } finally {
            val edit = settings.edit()
            ids.forEach { edit.remove("look_$it").remove("lookStrength_$it") }
            edit.commit()
        }
    }

    private data class Picture(val brightness: Int, val colourfulness: Int)

    /** Mean brightness and channel spread of a patch inside the monitor. */
    private fun picture(fromX: Float, toX: Float, fromY: Float = .22f, toY: Float = .55f): Picture {
        val bitmap = requireNotNull(instrument.uiAutomation.takeScreenshot())
        var light = 0L
        var spread = 0L
        var count = 0
        var y = (bitmap.height * fromY).toInt()
        while (y < bitmap.height * toY) {
            var x = (bitmap.width * fromX).toInt()
            while (x < bitmap.width * toX) {
                val c = bitmap.getPixel(x, y)
                val rgb = intArrayOf(c shr 16 and 255, c shr 8 and 255, c and 255)
                light += rgb.sum() / 3
                spread += rgb.max() - rgb.min()
                count++
                x += 6
            }
            y += 6
        }
        bitmap.recycle()
        return Picture((light / count).toInt(), (spread / count).toInt())
    }

    private fun assertNoPlaybackError() {
        check(device.findObject(By.textContains("Error")) == null) {
            "Ошибка превью: ${device.findObject(By.textContains("Error"))?.text}"
        }
    }

    private fun onControlProject(cursorUs: Long, block: (ProjectStore, Project) -> Unit) {
        val context = instrument.targetContext
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).forEach {
            instrument.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        ProjectStore(context).use { store ->
            val project = store.openControlProject()
            context.getSharedPreferences("workspace", 0).edit().putString("project", project.id).commit()
            StudioSettings.prefs(context, project.id).edit().putLong("cursor", cursorUs).commit()
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).use { block(store, project) }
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
