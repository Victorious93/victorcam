package com.victorious.cam.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ColorLutTest {
    private fun cube(size: Int, title: String = "t", map: (Float, Float, Float) -> Triple<Float, Float, Float>): String {
        val sb = StringBuilder("# test\nTITLE \"" + title + "\"\nLUT_3D_SIZE " + size + "\n")
        val m = (size - 1).toFloat()
        for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
            val (x, y, z) = map(r / m, g / m, b / m)
            sb.append(x).append(' ').append(y).append(' ').append(z).append('\n')
        }
        return sb.toString()
    }

    private fun expectFail(text: String) {
        try {
            CubeLutParser.parse(text)
            fail("expected parse failure")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun parsesIdentityCube() {
        val lut = CubeLutParser.parse(cube(5, "Neutral") { r, g, b -> Triple(r, g, b) })
        assertEquals(5, lut.size)
        assertEquals("Neutral", lut.title)
        val out = FloatArray(3)
        lut.sample(0.3f, 0.6f, 0.9f, out)
        assertEquals(0.3f, out[0], 1e-4f); assertEquals(0.6f, out[1], 1e-4f); assertEquals(0.9f, out[2], 1e-4f)
    }

    @Test
    fun redIsFastestAxis() {
        val lut = CubeLutParser.parse(cube(2) { r, _, _ -> Triple(r, 0f, 0f) })
        val out = FloatArray(3)
        lut.sample(1f, 0f, 0f, out)
        assertEquals(1f, out[0], 1e-5f)
        lut.sample(0f, 1f, 1f, out)
        assertEquals(0f, out[0], 1e-5f)
    }

    @Test
    fun trilinearInterpolates() {
        val lut = CubeLutParser.parse(cube(2) { r, g, b -> Triple(1f - r, g, b) })
        val out = FloatArray(3)
        lut.sample(0.25f, 0.5f, 0.75f, out)
        assertEquals(0.75f, out[0], 1e-5f)
        assertEquals(0.5f, out[1], 1e-5f)
        assertEquals(0.75f, out[2], 1e-5f)
    }

    @Test
    fun domainIsNormalised() {
        val text = "LUT_3D_SIZE 2\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 2 2 2\n" +
            "0 0 0\n2 0 0\n0 2 0\n2 2 0\n0 0 2\n2 0 2\n0 2 2\n2 2 2\n"
        val lut = CubeLutParser.parse(text)
        val out = FloatArray(3)
        lut.sample(1f, 1f, 1f, out)
        assertEquals(1f, out[0], 1e-5f)
    }

    @Test
    fun rejectsBadFiles() {
        expectFail("0 0 0\n")
        expectFail("TITLE \"x\"\n")
        expectFail("LUT_3D_SIZE 2\n0 0 0\n")
        expectFail("LUT_3D_SIZE 1\n0 0 0\n")
        expectFail("LUT_3D_SIZE 99\n")
        expectFail("LUT_1D_SIZE 16\n")
        expectFail("LUT_3D_SIZE 2\n0 0\n")
        expectFail(cube(2) { r, g, b -> Triple(r, g, b) } + "1 1 1\n")
    }

    @Test
    fun bakedTableIdentityIsClose() {
        val table = LutTable.bake(ColorLut.identity(17), 1f)
        for (v in listOf(0, 1, 37, 128, 200, 254, 255)) {
            val px = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            val out = table.map(px)
            assertTrue("v=" + v, kotlin.math.abs(((out shr 16) and 0xFF) - v) <= 2)
        }
        assertEquals(0xFF000000.toInt(), table.map(0xFF000000.toInt()))
        assertEquals(-1, table.map(-1))
    }

    @Test
    fun intensityZeroIgnoresLut() {
        val invert = CubeLutParser.parse(cube(3) { r, g, b -> Triple(1f - r, 1f - g, 1f - b) })
        val off = LutTable.bake(invert, 0f)
        val on = LutTable.bake(invert, 1f)
        val px = 0xFF000000.toInt()
        assertEquals(px, off.map(px))
        assertEquals(-1, on.map(px))
    }

    @Test
    fun applyKeepsAlpha() {
        val invert = CubeLutParser.parse(cube(3) { r, g, b -> Triple(1f - r, 1f - g, 1f - b) })
        val pixels = intArrayOf(0x40000000, 0x7FFFFFFF)
        LutTable.bake(invert, 1f).apply(pixels)
        assertEquals(0x40FFFFFF, pixels[0])
        assertEquals(0x7F000000, pixels[1])
    }
}
