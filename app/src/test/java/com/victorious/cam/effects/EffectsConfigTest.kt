package com.victorious.cam.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectsConfigTest {
    @Test
    fun defaultsAreIdentityAndOff() {
        val c = EffectsConfig()
        assertFalse(c.enabled)
        assertTrue(c.isIdentity)
        assertTrue(EffectsConfig(enabled = true).isIdentity)
    }

    @Test
    fun disabledIsIdentityEvenWithSettings() {
        assertTrue(EffectsConfig(enabled = false, zoom = 2f, preset = ColorPreset.MONO).isIdentity)
        assertFalse(EffectsConfig(enabled = true, zoom = 2f).isIdentity)
    }

    @Test
    fun clampPullsValuesIntoRange() {
        val c = EffectsConfig(
            blurRadius = 99, maskThreshold = 2f, edgeSoftness = -1f, presetIntensity = 5f,
            lutIntensity = -3f, brightness = 4f, contrast = -1f, saturation = 9f,
            zoom = 0.2f, panX = 3f, panY = -3f,
        ).clamped()
        assertEquals(EffectsConfig.MAX_BLUR, c.blurRadius)
        assertEquals(0.95f, c.maskThreshold, 0f)
        assertEquals(0f, c.edgeSoftness, 0f)
        assertEquals(1f, c.presetIntensity, 0f)
        assertEquals(0f, c.lutIntensity, 0f)
        assertEquals(1f, c.brightness, 0f)
        assertEquals(0f, c.contrast, 0f)
        assertEquals(2f, c.saturation, 0f)
        assertEquals(1f, c.zoom, 0f)
        assertEquals(1f, c.panX, 0f)
        assertEquals(-1f, c.panY, 0f)
        assertEquals(EffectsConfig.MIN_BLUR, EffectsConfig(blurRadius = -4).clamped().blurRadius)
        assertEquals(EffectsConfig.MAX_ZOOM, EffectsConfig(zoom = 50f).clamped().zoom, 0f)
    }

    @Test
    fun nanFallsBackToDefaults() {
        val c = EffectsConfig(zoom = Float.NaN, contrast = Float.POSITIVE_INFINITY, rotationDegrees = Float.NaN).clamped()
        assertEquals(1f, c.zoom, 0f)
        assertEquals(1f, c.contrast, 0f)
        assertEquals(0f, c.rotationDegrees, 0f)
    }

    @Test
    fun rotationWraps() {
        assertEquals(90f, EffectsConfig.wrapDegrees(450f), 1e-4f)
        assertEquals(-90f, EffectsConfig.wrapDegrees(270f), 1e-4f)
        assertEquals(180f, EffectsConfig.wrapDegrees(-180f), 1e-4f)
        assertEquals(0f, EffectsConfig.wrapDegrees(720f), 1e-4f)
    }

    @Test
    fun blankUrisBecomeNull() {
        val c = EffectsConfig(backgroundImageUri = "  ", lutUri = "").clamped()
        assertNull(c.backgroundImageUri)
        assertNull(c.lutUri)
        assertFalse(EffectsConfig(enabled = true, lutUri = "").clamped().hasLut)
    }

    @Test
    fun flagsReflectStages() {
        assertTrue(EffectsConfig(mirrorHorizontal = true).hasGeometry)
        assertTrue(EffectsConfig(rotationDegrees = 10f).hasGeometry)
        assertFalse(EffectsConfig(panX = 1f).hasGeometry)
        assertTrue(EffectsConfig(brightness = 0.2f).hasColorMatrix)
        assertFalse(EffectsConfig(preset = ColorPreset.MONO, presetIntensity = 0f).hasColorMatrix)
        assertTrue(EffectsConfig(background = BackgroundMode.BLUR).needsSegmentation)
        assertTrue(EffectsConfig(lutUri = "content://x/lut.cube").hasLut)
    }

    @Test
    fun resetKeepsSwitch() {
        val r = EffectsConfig(enabled = true, zoom = 3f, preset = ColorPreset.NEON).reset()
        assertEquals(EffectsConfig(enabled = true), r)
    }

    @Test
    fun codecRoundTrips() {
        val c = EffectsConfig(
            enabled = true, background = BackgroundMode.IMAGE, blurRadius = 7,
            backgroundColor = 0xFF00E5FF.toInt(), backgroundImageUri = "content://img/1",
            maskThreshold = 0.6f, edgeSoftness = 0.2f, preset = ColorPreset.SEPIA,
            presetIntensity = 0.5f, lutUri = "content://lut/2", lutIntensity = 0.7f,
            brightness = -0.1f, contrast = 1.2f, saturation = 0.8f, zoom = 2.5f,
            panX = 0.3f, panY = -0.4f, rotationDegrees = 33f, fillOnRotate = false,
            mirrorHorizontal = true, mirrorVertical = true,
        )
        assertEquals(c, EffectsConfigCodec.decode(EffectsConfigCodec.encode(c)))
    }

    @Test
    fun codecToleratesGarbage() {
        val c = EffectsConfigCodec.decode(
            mapOf("enabled" to "maybe", "background" to "LASER", "zoom" to "abc", "preset" to "nope", "panX" to "9")
        )
        assertFalse(c.enabled)
        assertEquals(BackgroundMode.NONE, c.background)
        assertEquals(1f, c.zoom, 0f)
        assertEquals(ColorPreset.NONE, c.preset)
        assertEquals(1f, c.panX, 0f)
        assertEquals(EffectsConfig(), EffectsConfigCodec.decode(emptyMap()))
    }
}
