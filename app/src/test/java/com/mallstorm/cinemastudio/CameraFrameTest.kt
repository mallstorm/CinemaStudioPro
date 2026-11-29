package com.mallstorm.cinemastudio

import org.junit.Assert.*
import org.junit.Test

class CameraFrameTest {
    @Test fun previewBoundsPreserveAspectAndCenterAcrossRotation() {
        listOf(800f to 400f,360f to 640f).forEach {(w,h)->
            listOf(16f/9,2.39f,9f/16).forEach {aspect->
                val frame=cameraFrame(w,h,aspect)
                assertEquals(aspect,frame.width/frame.height,.00001f)
                assertEquals(w/2,frame.left+frame.width/2,.0001f)
                assertEquals(h/2,frame.top+frame.height/2,.0001f)
                assertTrue(frame.left>=0 && frame.top>=0)
                assertTrue(frame.left+frame.width<=w+.001f && frame.top+frame.height<=h+.001f)
                assertTrue(frame.contains(w/2,h/2))
            }
        }
    }

    @Test fun videoSizeIncludesTheMp4RotationMetadata() {
        assertEquals(FrameSize(144,256),displayFrameSize(256,144,90))
        assertEquals(FrameSize(144,256),displayFrameSize(256,144,270))
        assertEquals(FrameSize(256,144),displayFrameSize(256,144,0))
        assertEquals(FrameSize(256,144),displayFrameSize(256,144,180))
    }
}
