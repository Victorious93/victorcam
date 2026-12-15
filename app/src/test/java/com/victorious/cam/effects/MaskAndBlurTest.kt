package com.victorious.cam.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskAndBlurTest {
    @Test
    fun smoothstepEdges() {
        assertEquals(0f, MaskMath.smoothstep(0.4f, 0.6f, 0.1f), 0f)
        assertEquals(1f, MaskMath.smoothstep(0.4f, 0.6f, 0.9f), 0f)
        assertEquals(0.5f, MaskMath.smoothstep(0.4f, 0.6f, 0.5f), 1e-6f)
        // Zero softness is a hard cut.
        assertEquals(1f, MaskMath.smoothstep(0.5f, 0.5f, 0.5f), 0f)
        assertEquals(0f, MaskMath.smoothstep(0.5f, 0.5f, 0.49f), 0f)
    }

    @Test
    fun alphaPixelsFollowThreshold() {
        val out = IntArray(4)
        MaskMath.toAlphaPixels(floatArrayOf(0f, 0.5f, 1f, Float.NaN), 0.5f, 0.1f, out)
        assertEquals(0, out[0])
        assertTrue((out[1] ushr 24) in 127..128) // midpoint, float rounding either way
        assertEquals(255, out[2] ushr 24)
        assertEquals(0, out[3])
        assertEquals(0, out[2] and 0xFFFFFF)
    }

    @Test
    fun temporalBlendMixes() {
        val cur = floatArrayOf(1f, 0f)
        MaskMath.temporalBlend(floatArrayOf(0f, 1f), cur, 0.25f)
        assertEquals(0.75f, cur[0], 1e-6f)
        assertEquals(0.25f, cur[1], 1e-6f)
        val same = floatArrayOf(0.3f)
        MaskMath.temporalBlend(null, same, 0.5f)
        MaskMath.temporalBlend(floatArrayOf(1f, 1f), same, 0.5f)
        assertEquals(0.3f, same[0], 0f)
    }

    @Test
    fun segmenterInputIsNormalisedRgb() {
        val out = FloatArray(6)
        SegmenterInput.fill(intArrayOf(0xFFFF8000.toInt(), 0xFF0000FF.toInt()), out)
        assertEquals(1f, out[0], 0f)
        assertEquals(128f / 255f, out[1], 1e-6f)
        assertEquals(0f, out[2], 0f)
        assertEquals(1f, out[5], 0f)
    }

    @Test
    fun blurOfFlatImageIsUnchanged() {
        val px = IntArray(12 * 8) { 0xFF336699.toInt() }
        BoxBlur.blur(px, 12, 8, 3, passes = 2)
        assertTrue(px.all { it == 0xFF336699.toInt() })
    }

    @Test
    fun blurSpreadsImpulseSymmetrically() {
        val w = 9
        val px = IntArray(w * w) { 0xFF000000.toInt() }
        px[4 * w + 4] = 0xFFFFFFFF.toInt()
        BoxBlur.blur(px, w, w, 1)
        val centre = (px[4 * w + 4] shr 16) and 0xFF
        assertEquals(255 / 9, centre)
        assertEquals(centre, (px[3 * w + 3] shr 16) and 0xFF)
        assertEquals(0, (px[0] shr 16) and 0xFF)
    }

    @Test
    fun blurRadiusZeroIsNoOp() {
        val px = intArrayOf(1, 2, 3, 4)
        assertSame(px, BoxBlur.blur(px, 2, 2, 0))
        assertEquals(listOf(1, 2, 3, 4), px.toList())
    }

    @Test
    fun radiusForScalesWithStrength() {
        assertEquals(1, BoxBlur.radiusFor(1, 4))
        assertEquals(13, BoxBlur.radiusFor(25, 4))
        assertEquals(13, BoxBlur.radiusFor(99, 4))
    }

    @Test
    fun sampleSizeKeepsEdgeUnderLimit() {
        assertEquals(1, EffectsMedia.sampleSizeFor(1920, 1080, 1920))
        assertEquals(2, EffectsMedia.sampleSizeFor(3840, 2160, 1920))
        assertEquals(4, EffectsMedia.sampleSizeFor(4000, 3000, 1920))
        assertEquals(8, EffectsMedia.sampleSizeFor(8000, 6000, 1920))
        assertEquals(1, EffectsMedia.sampleSizeFor(0, 0, 1920))
    }
}
