package com.victorious.cam.streamout

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameFitTest {
    @Test fun sameAspectFillsDestination() {
        assertEquals(FitRect(0, 0, 1280, 720), FrameFit.fit(1920, 1080, 1280, 720))
    }

    @Test fun portraitSourceIsPillarboxed() {
        val r = FrameFit.fit(720, 1280, 1280, 720)
        assertEquals(720, r.height)
        assertEquals(405, r.width)
        assertEquals(437, r.left)
    }

    @Test fun squareSourceInWideDestination() {
        assertEquals(FitRect(280, 0, 1000, 720), FrameFit.fit(500, 500, 1280, 720))
    }

    @Test fun ultraWideSourceIsLetterboxed() {
        val r = FrameFit.fit(2560, 720, 1280, 720)
        assertEquals(1280, r.width)
        assertEquals(360, r.height)
        assertEquals(180, r.top)
    }

    @Test fun degenerateInputsFillDestination() {
        assertEquals(FitRect(0, 0, 1280, 720), FrameFit.fit(0, 0, 1280, 720))
    }

    @Test fun scaledDown() {
        assertEquals(960 to 540, FrameFit.scaledDown(1920, 1080, 960))
        assertEquals(640 to 480, FrameFit.scaledDown(640, 480, 960))
        assertEquals(540 to 960, FrameFit.scaledDown(1080, 1920, 960))
        assertEquals(0 to 0, FrameFit.scaledDown(0, 10, 960))
    }
}
