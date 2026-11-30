package com.mallstorm.cinemastudio

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameRateChoiceTest {
    /** Ranges both cameras of the Redmi Note 10 Pro report on Android 13. */
    private val redmi = listOf(15 to 15, 8 to 30, 30 to 30)

    @Test fun autoExposureOnRedmiDeliversThirtyForUndeclaredRates() {
        listOf(24, 25, 30, 60).forEach { assertEquals("$it", 30, deliveredFrameRate(it, redmi, false)) }
        assertEquals(listOf(30), CAMERA_FRAME_RATES.filter { deliveredFrameRate(it, redmi, false) == it })
    }

    @Test fun manualSensorOffersRatesUpToThirty() {
        assertEquals(listOf(24, 25, 30), CAMERA_FRAME_RATES.filter { deliveredFrameRate(it, redmi, true) == it })
    }

    @Test fun declaredFixedRatesAreKept() {
        val ranges = listOf(24 to 24, 30 to 30, 60 to 60)
        assertEquals(24, deliveredFrameRate(24, ranges, false))
        assertEquals(60, deliveredFrameRate(60, ranges, false))
    }
}
