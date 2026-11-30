package com.mallstorm.cinemastudio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class LookPreviewTest {
    private val width = 32
    private val height = 18
    private val source = IntArray(width * height) {
        val x = it % width
        val y = it / width
        0xFF000000.toInt() or ((x * 8) shl 16) or ((y * 14) shl 8) or (if (x > 16) 220 else 40)
    }

    @Test fun everyLookKeepsTheSizeAndPictureContent() {
        StudioLook.entries.forEach { look ->
            val result = lookPreview(source, width, height, look)
            assertEquals(source.size, result.size)
            assertTrue(look.name, result.toSet().size > 8)
            assertTrue(look.name, result.all { it ushr 24 == 255 })
            if (look != StudioLook.NONE) assertFalse(look.name, result.contentEquals(source))
        }
        assertArrayEquals(source, lookPreview(source, width, height, StudioLook.NONE))
    }

    @Test fun noirIsMonochrome() {
        lookPreview(source, width, height, StudioLook.NOIR).forEach {
            assertTrue(abs((it shr 16 and 255) - (it and 255)) <= 1)
        }
    }

    @Test fun storedLookCodesStayStable() {
        assertEquals((0..13).toList(), StudioLook.entries.map { it.code })
        assertEquals(StudioLook.MINIATURE, StudioLook.from(13f))
    }
}
