package com.victorious.cam.scene

import org.junit.Assert.assertEquals
import org.junit.Test

class YuvToArgbTest {
    private fun rgb(c: Int) = Triple((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)

    @Test
    fun blackWhiteAndGrey() {
        assertEquals(Triple(0, 0, 0), rgb(YuvToArgb.argb(0, 0, 0)))
        assertEquals(Triple(255, 255, 255), rgb(YuvToArgb.argb(235 - 16, 0, 0)))
        val grey = rgb(YuvToArgb.argb(126 - 16, 0, 0))
        assertEquals(grey.first, grey.second)
        assertEquals(grey.second, grey.third)
        assertEquals(0xFF, YuvToArgb.argb(0, 0, 0) ushr 24)
    }

    @Test
    fun primaryRedIsRed() {
        // BT.601 red: Y=81, U=90, V=240
        val (r, g, b) = rgb(YuvToArgb.argb(81 - 16, 90 - 128, 240 - 128))
        org.junit.Assert.assertTrue("got $r,$g,$b", r > 240 && g < 15 && b < 15)
    }

    @Test
    fun stepFor() {
        assertEquals(1, YuvToArgb.stepFor(1280, 720, 1280))
        assertEquals(2, YuvToArgb.stepFor(1920, 1080, 1280))
        assertEquals(3, YuvToArgb.stepFor(2160, 3840, 1280))
    }

    @Test
    fun convertsSemiPlanarWithStridesCropAndStep() {
        // 4x2 image, Y row stride 6 (padding), NV12-style interleaved UV with pixel stride 2.
        val yRowStride = 6
        val y = ByteArray(yRowStride * 2) { 16 }
        for (x in 0 until 4) { y[x] = 235.toByte(); y[yRowStride + x] = 235.toByte() }
        val uv = ByteArray(8) { 128.toByte() }
        val u = uv.copyOfRange(0, uv.size)
        val v = uv.copyOfRange(1, uv.size)
        val out = IntArray(8)
        val size = YuvToArgb.convert(y, yRowStride, 1, u, v, 4, 2, 0, 0, 4, 2, 1, out)
        assertEquals(4 to 2, size)
        out.forEach { assertEquals(Triple(255, 255, 255), rgb(it)) }

        // Crop the right half at step 2 -> 1x1 output from pixel (2, 0).
        val small = IntArray(1)
        y[2] = 16
        val s2 = YuvToArgb.convert(y, yRowStride, 1, u, v, 4, 2, 2, 0, 2, 2, 2, small)
        assertEquals(1 to 1, s2)
        assertEquals(Triple(0, 0, 0), rgb(small[0]))
    }

    @Test
    fun outOfRangeChromaReadsAsNeutral() {
        val out = IntArray(4)
        YuvToArgb.convert(ByteArray(4) { 126.toByte() }, 2, 1, ByteArray(0), ByteArray(0), 1, 1, 0, 0, 2, 2, 1, out)
        val (r, g, b) = rgb(out[0])
        assertEquals(r, g)
        assertEquals(g, b)
    }
}
