package com.mallstorm.cinemastudio

import org.junit.Assert.*
import org.junit.Test

class FrameStepTest {
    @Test fun roundedMicrosecondsNeverTrapFrameStep() {
        listOf(FrameRate(24),FrameRate(25),FrameRate(30),FrameRate(24000,1001)).forEach {rate->
            var cursor=0L
            repeat(1000){index->
                cursor=rate.adjacentFrame(cursor,1)
                assertEquals(rate.frameUs(index+1L),cursor)
            }
            repeat(1000){cursor=rate.adjacentFrame(cursor,-1)}
            assertEquals(0L,cursor)
        }
    }
}
