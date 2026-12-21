package com.victorious.cam.testpattern

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TestPatternRendererTest {

    private val renderer = TestPatternRenderer()

    private fun render(c: TestPatternConfig, frame: Long = 0L, ms: Long = 1_700_000_000_000L): IntArray =
        renderer.renderNew(c, TestPatternFrameInfo(frame, ms, 30.0))

    private fun px(buf: IntArray, c: TestPatternConfig, x: Int, y: Int): Int = buf[y * c.width + x]

    private fun noHud(kind: TestPatternKind, res: TestPatternResolution = TestPatternResolution.P720) =
        TestPatternConfig(kind = kind, resolution = res, hud = HudOptions(false, false, false, false))

    @Test
    fun everyPatternAndResolution_fillsBufferWithOpaquePixels() {
        for (kind in TestPatternKind.entries) {
            for (res in TestPatternResolution.entries) {
                val c = TestPatternConfig(kind = kind, resolution = res, customLabel = "Moto G Play")
                val buf = render(c, frame = 17L)
                assertEquals(res.width * res.height, buf.size)
                assertTrue("$kind $res has transparent pixels", buf.all { (it ushr 24) == 0xFF })
                assertTrue("$kind $res is blank", buf.toSet().size > 3)
            }
        }
    }

    @Test
    fun rendering_isDeterministic() {
        for (kind in TestPatternKind.entries) {
            val c = TestPatternConfig(kind = kind, customLabel = "tag")
            assertArrayEquals(render(c, 45L), render(c, 45L))
        }
    }

    @Test
    fun smpte_hasStandardBarColoursAndPluge() {
        val c = noHud(TestPatternKind.SMPTE_BARS)
        val buf = render(c)
        val w = c.width
        val y = c.height / 3
        val expected = listOf(
            TestPatternRenderer.GRAY_75, TestPatternRenderer.YELLOW_75, TestPatternRenderer.CYAN_75,
            TestPatternRenderer.GREEN_75, TestPatternRenderer.MAGENTA_75, TestPatternRenderer.RED_75,
            TestPatternRenderer.BLUE_75
        )
        for (i in 0 until 7) {
            val x = (i * (w / 7)) + (w / 14)
            assertEquals("bar $i", expected[i], px(buf, c, x, y))
        }
        val by = c.height * 9 / 10
        val u = w / 28.0
        assertEquals(TestPatternRenderer.WHITE, px(buf, c, (7.5 * u).toInt(), by))
        assertEquals(TestPatternRenderer.I_SIGNAL, px(buf, c, (2.0 * u).toInt(), by))
        assertEquals(TestPatternRenderer.Q_SIGNAL, px(buf, c, (12.5 * u).toInt(), by))
        assertEquals(TestPatternRenderer.PLUGE_BELOW, px(buf, c, (20.6 * u).toInt(), by))
        assertEquals(TestPatternRenderer.BLACK, px(buf, c, (22.0 * u).toInt(), by))
        assertEquals(TestPatternRenderer.PLUGE_ABOVE, px(buf, c, (23.3 * u).toInt(), by))
    }

    @Test
    fun movingGrid_targetMovesBetweenFrames() {
        val c = noHud(TestPatternKind.MOVING_GRID)
        val a = render(c, 0L)
        val b = render(c, 10L)
        assertFalse(a.contentEquals(b))
        fun magentaCentroidX(buf: IntArray): Double {
            var sum = 0.0
            var n = 0
            for (i in buf.indices) {
                if (buf[i] == TestPatternRenderer.NEON_MAGENTA) {
                    sum += (i % c.width)
                    n++
                }
            }
            return if (n == 0) -1.0 else sum / n
        }
        val x0 = magentaCentroidX(a)
        val x1 = magentaCentroidX(b)
        assertTrue(x0 >= 0 && x1 >= 0)
        assertNotEquals(x0, x1, 1.0)
    }

    @Test
    fun orientation_isAsymmetricLeftRightAndTopBottom() {
        val c = noHud(TestPatternKind.ORIENTATION)
        val buf = render(c)
        val w = c.width
        val h = c.height
        var lr = 0
        var tb = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (px(buf, c, x, y) != px(buf, c, w - 1 - x, y)) lr++
                if (px(buf, c, x, y) != px(buf, c, x, h - 1 - y)) tb++
            }
        }
        assertTrue("orientation chart must not be left/right symmetric", lr > 100)
        assertTrue("orientation chart must not be top/bottom symmetric", tb > 100)
        // Corner keys.
        assertEquals(TestPatternRenderer.NEON_CYAN, px(buf, c, 1, 1))
        assertEquals(TestPatternRenderer.NEON_MAGENTA, px(buf, c, w - 2, 1))
        assertEquals(TestPatternRenderer.WHITE, px(buf, c, w - 2, h - 2))
    }

    @Test
    fun avSync_flashesWhiteOnSyncFramesOnly() {
        val c = noHud(TestPatternKind.AV_SYNC, TestPatternResolution.P480)
        fun whiteShare(frame: Long): Double {
            val buf = render(c, frame)
            return buf.count { it == TestPatternRenderer.WHITE }.toDouble() / buf.size
        }
        assertTrue(whiteShare(0L) > 0.8)
        assertTrue(whiteShare(30L) > 0.8)
        assertTrue(whiteShare(10L) < 0.2)
        val two = c.copy(syncIntervalSeconds = 2)
        val buf45 = renderer.renderNew(two, TestPatternFrameInfo(45L, 0L, 30.0))
        assertTrue(buf45.count { it == TestPatternRenderer.WHITE }.toDouble() / buf45.size < 0.2)
        val buf60 = renderer.renderNew(two, TestPatternFrameInfo(60L, 0L, 30.0))
        assertTrue(buf60.count { it == TestPatternRenderer.WHITE }.toDouble() / buf60.size > 0.8)
    }

    @Test
    fun hud_changesPixelsWhenEnabledOrLabelChanges() {
        val base = noHud(TestPatternKind.SMPTE_BARS)
        val plain = render(base, 5L)
        val withHud = render(base.copy(hud = HudOptions()), 5L)
        assertFalse(plain.contentEquals(withHud))
        val labelled = render(base.copy(customLabel = "BENCH-A"), 5L)
        assertFalse(plain.contentEquals(labelled))
        // Frame counter changes the HUD between frames even on a static pattern.
        assertFalse(render(base.copy(hud = HudOptions()), 5L).contentEquals(render(base.copy(hud = HudOptions()), 6L)))
    }

    @Test
    fun render_rejectsUndersizedBuffer() {
        try {
            renderer.render(TestPatternConfig(), TestPatternFrameInfo(0, 0, -1.0), IntArray(10))
            org.junit.Assert.fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
