package com.victorious.cam.testpattern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestPatternTimingTest {

    @Test
    fun frameInterval_matchesFps() {
        assertEquals(66_666_666L, TestPatternTiming.frameIntervalNanos(15))
        assertEquals(41_666_666L, TestPatternTiming.frameIntervalNanos(24))
        assertEquals(33_333_333L, TestPatternTiming.frameIntervalNanos(30))
        assertEquals(16_666_666L, TestPatternTiming.frameIntervalNanos(60))
        assertEquals(30L * 33_333_333L, TestPatternTiming.deadlineNanos(0L, 30L, 30))
        assertEquals(5_000L + 30L * 16_666_666L, TestPatternTiming.deadlineNanos(5_000L, 30L, 60))
    }

    @Test
    fun syncPeriod_isFpsTimesInterval() {
        assertEquals(30L, TestPatternTiming.syncPeriodFrames(30, 1))
        assertEquals(60L, TestPatternTiming.syncPeriodFrames(30, 2))
        assertEquals(120L, TestPatternTiming.syncPeriodFrames(60, 2))
        assertEquals(24L, TestPatternTiming.syncPeriodFrames(24, 1))
    }

    @Test
    fun flashLength_isAbout100ms() {
        assertEquals(2L, TestPatternTiming.flashLengthFrames(15))
        assertEquals(2L, TestPatternTiming.flashLengthFrames(24))
        assertEquals(3L, TestPatternTiming.flashLengthFrames(30))
        assertEquals(6L, TestPatternTiming.flashLengthFrames(60))
    }

    @Test
    fun flashAndSyncPoints_fireOncePerPeriod() {
        val fps = 30
        val flashes = (0L until 150L).filter { TestPatternTiming.isFlashFrame(it, fps, 1) }
        assertEquals(listOf(0L, 1L, 2L, 30L, 31L, 32L, 60L, 61L, 62L, 90L, 91L, 92L, 120L, 121L, 122L), flashes)
        val points = (0L until 150L).filter { TestPatternTiming.isSyncPoint(it, fps, 2) }
        assertEquals(listOf(0L, 60L, 120L), points)
        assertFalse(TestPatternTiming.isFlashFrame(-1L, fps, 1))
        assertEquals(2L, TestPatternTiming.syncIndex(120L, fps, 2))
        assertEquals(4000L, TestPatternTiming.syncOffsetMs(2L, 2))
    }

    @Test
    fun hudFormatting_isStable() {
        assertEquals("FRAME 00000042", TestPatternTiming.formatFrameCounter(42L))
        assertEquals("FRAME 00000000", TestPatternTiming.formatFrameCounter(-5L))
        // 01:02:03.004 UTC
        val ms = ((1 * 3600 + 2 * 60 + 3) * 1000 + 4).toLong()
        assertEquals("01:02:03.004 UTC (" + ms + ")", TestPatternTiming.formatTimestamp(ms))
        assertEquals("FPS 29.9 / 30", TestPatternTiming.formatFps(29.94, 30))
        assertEquals("FPS --.- / 30", TestPatternTiming.formatFps(-1.0, 30))
        assertEquals("1280X720 16:9 30FPS", TestPatternTiming.formatResolution(TestPatternResolution.P720, 30))
    }

    @Test
    fun hudText_onlyUsesGlyphsInTheBuiltInFont() {
        val texts = listOf(
            TestPatternTiming.formatFrameCounter(7L),
            TestPatternTiming.formatTimestamp(1_700_000_000_123L),
            TestPatternTiming.formatFps(59.8, 60),
            TestPatternTiming.formatFps(-1.0, 60),
            TestPatternTiming.formatResolution(TestPatternResolution.P1080, 24),
            "VICTORCAM", "TOP", "BOTTOM", "LEFT", "RIGHT", "SYNC #00001", "T+2000MS  EVERY 2S"
        )
        for (t in texts) for (ch in t) assertTrue("missing glyph for '$ch' in $t", BitmapFont.supports(ch))
    }

    @Test
    fun bounce_isTriangleWaveWithinSpan() {
        assertEquals(0, TestPatternTiming.bouncePosition(0L, 60L, 100))
        assertEquals(100, TestPatternTiming.bouncePosition(30L, 60L, 100))
        assertEquals(0, TestPatternTiming.bouncePosition(60L, 60L, 100))
        assertEquals(50, TestPatternTiming.bouncePosition(15L, 60L, 100))
        for (f in 0L until 200L) {
            val p = TestPatternTiming.bouncePosition(f, 48L, 37)
            assertTrue(p in 0..37)
        }
        assertEquals(0, TestPatternTiming.bouncePosition(5L, 60L, 0))
    }

    @Test
    fun measuredFps_reportsRateOverWindow() {
        val t = MeasuredFpsTracker(windowSize = 10)
        assertEquals(-1.0, t.record(0L), 0.0)
        var v = -1.0
        for (i in 1..9) v = t.record(i * 33_333_333L)
        assertEquals(30.0, v, 0.01)
        assertTrue(v > 0)
    }
}
