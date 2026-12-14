package com.victorious.cam.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipRecordingLoopTest {

    /** Virtual clock: sleeping advances time. */
    private class Clock {
        var now = 1_000L
        fun sleep(ms: Long) { now += ms }
    }

    @Test
    fun plan_defaultsAndClamps() {
        assertEquals(10_000L, ClipPlan.fromIntent(0, 0L).durationMs)
        assertEquals(30_000L, ClipPlan.fromIntent(30, 0L).durationMs)
        assertEquals(10_000L, ClipPlan.fromIntent(-5, 0L).durationMs)
        assertEquals(1_000L, ClipPlan.fromIntent(1, 0L).durationMs)
        assertEquals(120_000L, ClipPlan.fromIntent(3600, 0L).durationMs)
        assertEquals(0L, ClipPlan.fromIntent(5, -1L).maxBytes)
        assertEquals(5_000_000L, ClipPlan.fromIntent(5, 5_000_000L).maxBytes)
        assertEquals(33L, ClipPlan(1000L).frameIntervalMs)
    }

    @Test
    fun runsForTheDurationAtRoughlyTheFrameRate() {
        val c = Clock()
        var pushed = 0
        val loop = ClipRecordingLoop<Int>(
            nowMs = { c.now }, sleepMs = c::sleep,
            nextFrame = { 1 }, push = { pushed++ }, sizeBytes = { 0L }
        )
        val out = loop.run(ClipPlan(durationMs = 2_000L)) { false }
        assertEquals(ClipEnd.DURATION_REACHED, out.end)
        assertEquals(pushed, out.frames)
        assertTrue("frames=" + out.frames, out.frames in 58..62)
        assertTrue(out.usable)
    }

    @Test
    fun userStopEndsEarlyAndKeepsFrames() {
        val c = Clock()
        var pushed = 0
        val loop = ClipRecordingLoop<Int>(
            nowMs = { c.now }, sleepMs = c::sleep,
            nextFrame = { 1 }, push = { pushed++ }, sizeBytes = { 0L }
        )
        val out = loop.run(ClipPlan(durationMs = 60_000L)) { pushed >= 10 }
        assertEquals(ClipEnd.STOPPED_BY_USER, out.end)
        assertEquals(10, out.frames)
        assertTrue(out.usable)
    }

    @Test
    fun sizeLimitStopsAfterAtLeastOneFrame() {
        val c = Clock()
        var pushed = 0
        val loop = ClipRecordingLoop<Int>(
            nowMs = { c.now }, sleepMs = c::sleep,
            nextFrame = { 1 }, push = { pushed++ }, sizeBytes = { pushed * 1_000L }
        )
        val out = loop.run(ClipPlan(durationMs = 60_000L, maxBytes = 5_000L)) { false }
        assertEquals(ClipEnd.SIZE_LIMIT, out.end)
        assertEquals(5, out.frames)

        // Even if the file is "already too big", one frame is written so the MP4 is valid.
        val c2 = Clock()
        var p2 = 0
        val tiny = ClipRecordingLoop<Int>(
            nowMs = { c2.now }, sleepMs = c2::sleep,
            nextFrame = { 1 }, push = { p2++ }, sizeBytes = { 1_000_000L }
        )
        assertEquals(1, tiny.run(ClipPlan(durationMs = 60_000L, maxBytes = 10L)) { false }.frames)
    }

    @Test
    fun lostFeedEndsAfterGraceAndIsUnusableWithNoFrames() {
        val c = Clock()
        val loop = ClipRecordingLoop<Int>(
            nowMs = { c.now }, sleepMs = c::sleep,
            nextFrame = { null }, push = { }, sizeBytes = { 0L }
        )
        val out = loop.run(ClipPlan(durationMs = 60_000L)) { false }
        assertEquals(ClipEnd.FEED_LOST, out.end)
        assertFalse(out.usable)
        assertTrue(out.elapsedMs in 2_000L..2_100L)
    }

    @Test
    fun briefGapDoesNotEndTheClip() {
        val c = Clock()
        var calls = 0
        val loop = ClipRecordingLoop<Int>(
            nowMs = { c.now }, sleepMs = c::sleep,
            nextFrame = { calls++; if (calls in 10..20) null else 1 }, push = { }, sizeBytes = { 0L }
        )
        assertEquals(ClipEnd.DURATION_REACHED, loop.run(ClipPlan(durationMs = 1_000L)) { false }.end)
    }

    @Test
    fun slowSinkDoesNotBurstToCatchUp() {
        val c = Clock()
        var pushed = 0
        val loop = ClipRecordingLoop<Int>(
            nowMs = { c.now }, sleepMs = c::sleep,
            nextFrame = { 1 }, push = { pushed++; c.now += 200 }, sizeBytes = { 0L }
        )
        val out = loop.run(ClipPlan(durationMs = 2_000L)) { false }
        assertEquals(ClipEnd.DURATION_REACHED, out.end)
        assertTrue("frames=" + out.frames, out.frames in 9..11) // ~200 ms per frame, never a burst
    }

    @Test
    fun evenClipSize_isEvenAndBounded() {
        assertEquals(CaptureMath.Size(1280, 720), CaptureMath.evenClipSize(1280, 720))
        assertEquals(CaptureMath.Size(1280, 720), CaptureMath.evenClipSize(1920, 1080))
        assertEquals(CaptureMath.Size(720, 1280), CaptureMath.evenClipSize(1080, 1920))
        assertEquals(CaptureMath.Size(600, 400), CaptureMath.evenClipSize(601, 401))
        assertEquals(CaptureMath.Size(2, 2), CaptureMath.evenClipSize(1, 1))
    }
}
