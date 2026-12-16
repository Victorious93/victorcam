package com.victorious.cam.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraMathTest {
    private fun assertPoint(ex: Float, ey: Float, p: Pair<Float, Float>) {
        assertEquals(ex, p.first, 1e-4f)
        assertEquals(ey, p.second, 1e-4f)
    }

    @Test
    fun normalizesRotation() {
        assertEquals(0, CameraMath.normalizeRotation(360))
        assertEquals(270, CameraMath.normalizeRotation(-90))
        assertEquals(90, CameraMath.normalizeRotation(450))
    }

    @Test
    fun rotatedSizeSwapsForQuarterTurns() {
        assertEquals(480 to 640, CameraMath.rotatedSize(640, 480, 90))
        assertEquals(640 to 480, CameraMath.rotatedSize(640, 480, 180))
        assertEquals(480 to 640, CameraMath.rotatedSize(640, 480, 270))
    }

    @Test
    fun displayToBufferInvertsEachRotation() {
        // Top-left of the displayed frame:
        assertPoint(0f, 0f, CameraMath.displayToBuffer(0f, 0f, 0, false))
        assertPoint(0f, 1f, CameraMath.displayToBuffer(0f, 0f, 90, false))
        assertPoint(1f, 1f, CameraMath.displayToBuffer(0f, 0f, 180, false))
        assertPoint(1f, 0f, CameraMath.displayToBuffer(0f, 0f, 270, false))
        // A non-symmetric point at 90 degrees: displayed (0.2, 0.7) came from buffer (0.7, 0.8).
        assertPoint(0.7f, 0.8f, CameraMath.displayToBuffer(0.2f, 0.7f, 90, false))
    }

    @Test
    fun displayToBufferUndoesMirrorFirst() {
        assertPoint(0.8f, 0.3f, CameraMath.displayToBuffer(0.2f, 0.3f, 0, true))
        // Mirrored then 270: displayed (0.2, 0.3) -> unmirrored (0.8, 0.3) -> buffer (0.7, 0.8)
        assertPoint(0.7f, 0.8f, CameraMath.displayToBuffer(0.2f, 0.3f, 270, true))
    }

    @Test
    fun displayToBufferClampsInput() {
        assertPoint(1f, 0f, CameraMath.displayToBuffer(5f, -2f, 0, false))
    }

    @Test
    fun pickFpsRangePrefersFixedThenTopMatch() {
        val ranges = listOf(15..30, 30..30, 7..30, 24..24)
        assertEquals(30..30, CameraMath.pickFpsRange(30, ranges))
        assertEquals(15..30, CameraMath.pickFpsRange(30, listOf(15..30, 7..30)))
        assertEquals(24..24, CameraMath.pickFpsRange(24, ranges))
    }

    @Test
    fun pickFpsRangeFallsBackSensibly() {
        // 24 not a top: narrowest containing range.
        assertEquals(15..30, CameraMath.pickFpsRange(24, listOf(7..30, 15..30)))
        // 60 unsupported: highest top below.
        assertEquals(30..30, CameraMath.pickFpsRange(60, listOf(15..30, 30..30)))
        // Only ranges above the target: lowest one.
        assertEquals(30..60, CameraMath.pickFpsRange(15, listOf(30..60, 60..120)))
        assertNull(CameraMath.pickFpsRange(30, emptyList()))
    }

    @Test
    fun throttleLimitsRateWithJitterTolerance() {
        val ms = 1_000_000L
        val t = FrameThrottle(30)
        // 60 fps input -> about half let through.
        val passed60 = (0 until 60).count { t.shouldEmit(it * 16_667_000L) }
        assertTrue("passed=$passed60", passed60 in 28..32)
        // 30 fps input with jitter (32 ms gaps) all pass at a 30 fps target.
        t.reset(30)
        var now = 0L
        var passed = 0
        repeat(30) { if (t.shouldEmit(now)) passed++; now += 32 * ms }
        assertEquals(30, passed)
        assertFalse(t.shouldEmit(now - 31 * ms + 5 * ms))
    }

    @Test
    fun settingsKnowWhenToRebind() {
        val s = CameraSettings()
        assertFalse(s.copy(torch = true).needsRebindFrom(s))
        assertFalse(s.copy(mirrorFront = false).needsRebindFrom(s))
        assertTrue(s.copy(lens = CameraLens.FRONT).needsRebindFrom(s))
        assertTrue(s.copy(fps = 60).needsRebindFrom(s))
        assertTrue(s.copy(resolution = CameraResolution.FHD_1080).needsRebindFrom(s))
        assertTrue(s.copy(lens = CameraLens.FRONT).mirrored)
        assertFalse(s.mirrored)
    }

    @Test
    fun permissionLogic() {
        assertEquals(CameraPermissionState.GRANTED, CameraPermissionLogic.resolve(true, true, true))
        assertEquals(CameraPermissionState.REQUEST, CameraPermissionLogic.resolve(false, false, false))
        assertEquals(CameraPermissionState.EXPLAIN_THEN_REQUEST, CameraPermissionLogic.resolve(false, true, true))
        assertEquals(CameraPermissionState.OPEN_SETTINGS, CameraPermissionLogic.resolve(false, false, true))
    }
}
