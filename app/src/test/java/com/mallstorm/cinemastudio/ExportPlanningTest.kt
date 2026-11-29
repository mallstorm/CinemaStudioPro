package com.mallstorm.cinemastudio

import org.junit.Assert.*
import org.junit.Test

class ExportPlanningTest {
    @Test
    fun requestedSizesMatchTheTwoDeliveryFormats() {
        assertEquals(FrameSize(1920, 1080), CanvasFormat.WIDE.size(1080))
        assertEquals(FrameSize(1280, 720), CanvasFormat.WIDE.size(720))
        assertEquals(FrameSize(1920, 804), CanvasFormat.CINEMA.size(1080))
        assertEquals(FrameSize(1280, 536), CanvasFormat.CINEMA.size(720))
        val requested = CanvasFormat.CINEMA.size(1080)
        val aligned = alignedCandidates(requested, 16, 16).first { it.height % 16 == 0 }
        val ratio = aligned.width.toDouble() / aligned.height
        assertTrue(aligned.width % 16 == 0 && aligned.width <= requested.width && aligned.height <= requested.height)
        assertEquals(CanvasFormat.CINEMA.aspect, ratio, .012)
    }

    @Test
    fun rangeKeepsTimeOffsetsAndKeepsAlreadyStartedFades() {
        val clip = RenderClip("shot", "/test.mp4", "video", 2_000_000, 4_000_000, 700_000,
            fadeInUs = 1_000_000, fadeOutUs = 500_000, embeddedAudio = false)
        val source = CompositionPlan(listOf(RenderTrack("video", "video", listOf(clip))))
        val window = source.window(2_500_000, 5_800_000)
        val cropped = window.tracks.single().clips.single()
        assertEquals(3_300_000L, window.durationUs)
        assertEquals(0L, cropped.startUs)
        assertEquals(1_200_000L, cropped.sourceOffsetUs)
        assertFalse(cropped.embeddedAudio)
        assertEquals(.5f, cropped.opacityAtOffset(0), .001f)
        assertEquals(.6f, cropped.opacityAtOffset(3_200_000), .001f)
        assertEquals(0f, cropped.opacityAtOffset(cropped.durationUs), .001f)
    }

    @Test
    fun gapOnlyRangeKeepsItsLength() {
        val clip = RenderClip("later", "/test.mp4", "video", 3_000_000, 1_000_000, 0)
        val window = CompositionPlan(listOf(RenderTrack("video", "video", listOf(clip))))
            .window(500_000, 1_750_000)
        assertEquals(1_250_000L, window.durationUs)
        assertTrue(window.tracks.single().clips.isEmpty())
    }

    @Test
    fun timesParseWithoutFloatingPointRounding() {
        assertEquals(12_250_001L, parseTimelineSeconds("12,250001"))
        assertEquals(5_000_000L, parseTimelineSeconds("5"))
        assertEquals("12.25", timelineSeconds(12_250_000))
        assertNull(parseTimelineSeconds("5:12"))
        assertNull(parseTimelineSeconds("1.0000001"))
        assertNull(parseTimelineSeconds("-1"))
    }
}
