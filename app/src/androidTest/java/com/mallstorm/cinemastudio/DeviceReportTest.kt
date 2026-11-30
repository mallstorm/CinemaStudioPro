package com.mallstorm.cinemastudio

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class DeviceReportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun reportDescribesTheDeviceAndItsCameras() {
        val report = buildDeviceReport(context)
        listOf(Build.MODEL, "КАМЕРА ", "ЗАПИСЬ ЧЕРЕЗ CameraX", ": SDR — ", "КОДЕРЫ", "ИТОГ HDR").forEach {
            assertTrue("$it\n$report", report.contains(it))
        }
        assertFalse(report, report.contains("не удалось прочитать"))
    }

    @Test fun verdictNeverPromisesHdrWithoutCameraAndEncoder() {
        assertTrue(hdrVerdict(32, listOf("0"), listOf("0"), true).contains("Android 13"))
        assertTrue(hdrVerdict(33, emptyList(), emptyList(), true).contains("ни одна камера"))
        assertTrue(hdrVerdict(33, listOf("0"), listOf("0"), false).contains("недоступны"))
        assertTrue(hdrVerdict(33, listOf("0"), listOf("0"), true).contains("ещё не реализована"))
    }
}
