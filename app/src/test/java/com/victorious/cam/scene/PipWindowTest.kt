package com.victorious.cam.scene

import com.victorious.cam.pipeline.PipCorner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PipWindowTest {
    private val w = 1280
    private val h = 720
    private val eps = 1e-4f

    private fun assertNear(a: Int, b: Int) = assertTrue("$a vs $b", kotlin.math.abs(a - b) <= 1)

    private fun assertInside(p: PipWindow) {
        val c = p.clamped(w, h)
        assertTrue(c.left >= 0f && c.top >= 0f)
        assertTrue(c.left + c.widthFraction <= 1f + eps)
        assertTrue(c.top + c.heightFraction(w, h) <= 1f + eps)
    }

    @Test
    fun heightFollowsAspectAndOutputShape() {
        // 0.3 of 1280 = 384 px wide; 3:4 -> 512 px tall = 0.7111 of 720.
        assertEquals(512f / 720f, PipWindow(widthFraction = 0.3f, aspect = 0.75f).heightFraction(w, h), eps)
        assertEquals(0.3f * 1280f / (16f / 9f) / 720f, PipWindow(widthFraction = 0.3f, aspect = 16f / 9f).heightFraction(w, h), eps)
    }

    @Test
    fun moveClampsToEdges() {
        val p = PipWindow(left = 0.5f, top = 0.1f, widthFraction = 0.3f, aspect = 16f / 9f)
        val right = p.movedBy(2f, 0f, w, h)
        assertEquals(1f - 0.3f, right.left, eps)
        val upLeft = p.movedBy(-5f, -5f, w, h)
        assertEquals(0f, upLeft.left, eps)
        assertEquals(0f, upLeft.top, eps)
        val down = p.movedBy(0f, 9f, w, h)
        assertEquals(1f - down.heightFraction(w, h), down.top, eps)
    }

    @Test
    fun scaleKeepsCentreAndRespectsLimits() {
        val p = PipWindow(left = 0.4f, top = 0.3f, widthFraction = 0.2f, aspect = 16f / 9f).clamped(w, h)
        val cx = p.left + p.widthFraction / 2f
        val cy = p.top + p.heightFraction(w, h) / 2f
        val bigger = p.scaledBy(1.5f, w, h)
        assertEquals(0.3f, bigger.widthFraction, eps)
        assertEquals(cx, bigger.left + bigger.widthFraction / 2f, eps)
        assertEquals(cy, bigger.top + bigger.heightFraction(w, h) / 2f, eps)
        assertEquals(PipWindow.MIN_WIDTH, p.scaledBy(0.01f, w, h).widthFraction, eps)
        assertEquals(PipWindow.MAX_WIDTH, p.scaledBy(100f, w, h).widthFraction, eps)
        assertInside(p.scaledBy(100f, w, h))
        // Bad factors leave it unchanged.
        assertEquals(p, p.scaledBy(Float.NaN, w, h))
        assertEquals(p, p.scaledBy(-2f, w, h))
    }

    @Test
    fun tallWindowIsCappedByOutputHeight() {
        // 9:16 window on a 16:9 output: full height is reached at width 0.3164.
        val p = PipWindow(widthFraction = 0.9f, aspect = 9f / 16f).clamped(w, h)
        assertEquals(1f, p.heightFraction(w, h), eps)
        assertEquals((9f / 16f) * 720f / 1280f, p.widthFraction, eps)
        assertInside(p)
    }

    @Test
    fun aspectAndNonFiniteValuesAreClamped() {
        val p = PipWindow(left = Float.NaN, top = Float.POSITIVE_INFINITY, widthFraction = Float.NaN, aspect = 50f).clamped(w, h)
        assertEquals(PipWindow.MAX_ASPECT, p.aspect, eps)
        assertEquals(PipWindow.DEFAULT_WIDTH, p.widthFraction, eps)
        assertInside(p)
    }

    @Test
    fun snapsToEachCornerWithMargin() {
        val p = PipWindow(widthFraction = 0.25f, aspect = 1f)
        val m = 0.04f * 720f
        val tl = p.snappedTo(PipCorner.TOP_LEFT, w, h).toPixelRect(w, h)
        assertNear(m.toInt(), tl.left)
        assertNear(m.toInt(), tl.top)
        val br = p.snappedTo(PipCorner.BOTTOM_RIGHT, w, h).toPixelRect(w, h)
        assertNear((1280 - m).toInt(), br.right)
        assertNear((720 - m).toInt(), br.bottom)
        val tr = p.snappedTo(PipCorner.TOP_RIGHT, w, h).toPixelRect(w, h)
        assertEquals(br.right, tr.right)
        assertEquals(tl.top, tr.top)
        // Square in pixels.
        assertNear(br.width, br.height)
    }

    @Test
    fun aspectChangeKeepsCentre() {
        val p = PipWindow(left = 0.3f, top = 0.2f, widthFraction = 0.3f, aspect = 1f).clamped(w, h)
        val cx = p.left + p.widthFraction / 2f
        val cy = p.top + p.heightFraction(w, h) / 2f
        val q = p.withAspect(16f / 9f, w, h)
        assertEquals(cx, q.left + q.widthFraction / 2f, eps)
        assertEquals(cy, q.top + q.heightFraction(w, h) / 2f, eps)
    }

    @Test
    fun withWidthSetsWidth() {
        assertEquals(0.5f, PipWindow(widthFraction = 0.2f, aspect = 16f / 9f).withWidth(0.5f, w, h).widthFraction, eps)
    }

    @Test
    fun containsAndLocalPoint() {
        val p = PipWindow(left = 0.5f, top = 0.5f, widthFraction = 0.25f, aspect = 16f / 9f).clamped(w, h)
        val ph = p.heightFraction(w, h)
        assertTrue(p.contains(0.6f, 0.6f, w, h))
        assertFalse(p.contains(0.4f, 0.6f, w, h))
        val (lx, ly) = p.localPoint(0.5f + 0.125f, 0.5f + ph / 2f, w, h)
        assertEquals(0.5f, lx, eps)
        assertEquals(0.5f, ly, eps)
    }

    @Test
    fun pixelRectIsInsideAndNonEmpty() {
        val r = PipWindow(left = 0.99f, top = 0.99f, widthFraction = 0.12f, aspect = 2.5f).toPixelRect(w, h)
        assertTrue(r.left >= 0 && r.top >= 0 && r.right <= w && r.bottom <= h)
        assertTrue(r.width > 0 && r.height > 0)
    }
}
