package com.victorious.cam.effects

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransformMathTest {
    private val w = 1280
    private val h = 720

    private fun assertPoint(ex: Float, ey: Float, p: Pair<Float, Float>, eps: Float = 1e-2f) {
        assertEquals(ex, p.first, eps)
        assertEquals(ey, p.second, eps)
    }

    @Test
    fun defaultConfigIsIdentity() {
        assertArrayEquals(TransformMath.identity(), TransformMath.frameMatrix(w, h, EffectsConfig()), 1e-4f)
    }

    @Test
    fun mirrorHorizontalFlipsX() {
        val m = TransformMath.frameMatrix(w, h, EffectsConfig(mirrorHorizontal = true))
        assertPoint(1280f, 100f, TransformMath.mapPoint(m, 0f, 100f))
        assertPoint(640f, 360f, TransformMath.mapPoint(m, 640f, 360f))
    }

    @Test
    fun mirrorVerticalFlipsY() {
        val m = TransformMath.frameMatrix(w, h, EffectsConfig(mirrorVertical = true))
        assertPoint(10f, 720f, TransformMath.mapPoint(m, 10f, 0f))
    }

    @Test
    fun zoomScalesAboutCentre() {
        val m = TransformMath.frameMatrix(w, h, EffectsConfig(zoom = 2f))
        assertPoint(640f, 360f, TransformMath.mapPoint(m, 640f, 360f))
        assertPoint(-640f, -360f, TransformMath.mapPoint(m, 0f, 0f))
    }

    @Test
    fun panIsLimitedToZoomedArea() {
        val right = TransformMath.frameMatrix(w, h, EffectsConfig(zoom = 2f, panX = 1f))
        // Full right pan puts the source's right edge on the output's right edge.
        assertPoint(1280f, 360f, TransformMath.mapPoint(right, 1280f, 360f))
        val down = TransformMath.frameMatrix(w, h, EffectsConfig(zoom = 2f, panY = -1f))
        assertPoint(640f, 0f, TransformMath.mapPoint(down, 640f, 0f))
        // No zoom, no pan room.
        assertArrayEquals(TransformMath.identity(), TransformMath.frameMatrix(w, h, EffectsConfig(panX = 1f, panY = 1f)), 1e-4f)
        assertEquals(0f, TransformMath.maxPanOffset(100, 1f), 0f)
        assertEquals(50f, TransformMath.maxPanOffset(100, 2f), 0f)
    }

    @Test
    fun rotate90IsClockwise() {
        val m = TransformMath.rotate(90f)
        assertPoint(0f, 1f, TransformMath.mapPoint(m, 1f, 0f), 1e-5f)
    }

    @Test
    fun coverScaleRemovesCorners() {
        assertEquals(1f, TransformMath.coverScale(w, h, 0f), 1e-5f)
        assertEquals(1f, TransformMath.coverScale(w, h, 180f), 1e-4f)
        // 90° on 16:9 needs 16/9 to cover the long side.
        assertEquals(1280f / 720f, TransformMath.coverScale(w, h, 90f), 1e-3f)
        assertEquals(1f, TransformMath.coverScale(0, h, 30f), 0f)
        // With fill, all output corners map back inside the source.
        val cfg = EffectsConfig(rotationDegrees = 25f)
        val inv = TransformMath.invert(TransformMath.frameMatrix(w, h, cfg))!!
        for ((x, y) in listOf(0f to 0f, 1280f to 0f, 0f to 720f, 1280f to 720f)) {
            val (sx, sy) = TransformMath.mapPoint(inv, x, y)
            assertTrue(sx >= -0.5f && sx <= 1280.5f && sy >= -0.5f && sy <= 720.5f)
        }
    }

    @Test
    fun fillOffKeepsScale() {
        val cfg = EffectsConfig(rotationDegrees = 25f, fillOnRotate = false)
        assertEquals(1f, TransformMath.effectiveScale(w, h, cfg), 1e-5f)
        assertEquals(2f, TransformMath.effectiveScale(w, h, EffectsConfig(zoom = 2f)), 1e-5f)
    }

    @Test
    fun invertRoundTrips() {
        val m = TransformMath.frameMatrix(w, h, EffectsConfig(zoom = 1.7f, panX = 0.4f, rotationDegrees = -33f, mirrorHorizontal = true))
        val inv = TransformMath.invert(m)!!
        assertArrayEquals(TransformMath.identity(), TransformMath.multiply(inv, m), 1e-4f)
        assertNull(TransformMath.invert(TransformMath.scale(0f, 1f)))
    }

    @Test
    fun coverCropCentres() {
        // Square image into 16:9 frame: crop top and bottom.
        assertArrayEquals(intArrayOf(0, 218, 1000, 781), TransformMath.coverCrop(1000, 1000, 1280, 720))
        // Very wide image: crop the sides.
        assertArrayEquals(intArrayOf(500, 0, 1780, 720), TransformMath.coverCrop(2280, 720, 1280, 720))
        assertArrayEquals(intArrayOf(0, 0, 1280, 720), TransformMath.coverCrop(1280, 720, 1280, 720))
    }
}
