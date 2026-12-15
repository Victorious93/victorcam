package com.victorious.cam.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF

    @Test
    fun identityLeavesPixels() {
        val px = rgb(12, 200, 99)
        assertEquals(px, ColorMatrixMath.applyToPixel(ColorMatrixMath.identity(), px))
        assertTrue(ColorMatrixMath.isIdentity(ColorMatrixMath.forConfig(EffectsConfig())))
    }

    @Test
    fun saturationZeroIsGrey() {
        val out = ColorMatrixMath.applyToPixel(ColorMatrixMath.saturation(0f), rgb(255, 0, 0))
        assertEquals(r(out), g(out))
        assertEquals(g(out), b(out))
        assertEquals(54, r(out)) // 0.2126 * 255
    }

    @Test
    fun brightnessAndContrastClamp() {
        val bright = ColorMatrixMath.applyToPixel(ColorMatrixMath.brightness(1f), rgb(200, 100, 0))
        assertEquals(255, r(bright))
        assertEquals(228, g(bright))
        val flat = ColorMatrixMath.applyToPixel(ColorMatrixMath.contrast(0f), rgb(10, 240, 77))
        assertEquals(128, r(flat)); assertEquals(128, g(flat)); assertEquals(128, b(flat))
    }

    @Test
    fun alphaIsKept() {
        val px = (0x80 shl 24) or (10 shl 16)
        val out = ColorMatrixMath.applyToPixel(ColorMatrixMath.preset(ColorPreset.VIVID), px)
        assertEquals(0x80, (out ushr 24) and 0xFF)
    }

    @Test
    fun concatAppliesRightFirst() {
        val a = ColorMatrixMath.brightness(0.5f)
        val b = ColorMatrixMath.contrast(0f)
        // contrast 0 then +64: everything becomes 192.
        val out = ColorMatrixMath.applyToPixel(ColorMatrixMath.concat(a, b), rgb(0, 50, 255))
        assertEquals(192, r(out)); assertEquals(192, b(out))
    }

    @Test
    fun intensityZeroIsIdentity() {
        ColorPreset.entries.forEach { p ->
            assertTrue(ColorMatrixMath.isIdentity(ColorMatrixMath.lerpFromIdentity(ColorMatrixMath.preset(p), 0f)))
        }
        assertTrue(ColorMatrixMath.isIdentity(ColorMatrixMath.forConfig(EffectsConfig(preset = ColorPreset.SEPIA, presetIntensity = 0f))))
        assertFalse(ColorMatrixMath.isIdentity(ColorMatrixMath.forConfig(EffectsConfig(preset = ColorPreset.SEPIA))))
    }

    @Test
    fun monoPresetsAreGrey() {
        for (p in listOf(ColorPreset.MONO, ColorPreset.NOIR)) {
            val out = ColorMatrixMath.applyToPixel(ColorMatrixMath.preset(p), rgb(30, 160, 220))
            assertEquals(r(out), g(out)); assertEquals(g(out), b(out))
        }
    }

    @Test
    fun warmPushesRedOverBlue() {
        val out = ColorMatrixMath.applyToPixel(ColorMatrixMath.preset(ColorPreset.WARM), rgb(128, 128, 128))
        assertTrue(r(out) > b(out))
        val cool = ColorMatrixMath.applyToPixel(ColorMatrixMath.preset(ColorPreset.COOL), rgb(128, 128, 128))
        assertTrue(b(cool) > r(cool))
    }
}
