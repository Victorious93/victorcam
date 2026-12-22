package com.victorious.cam.testpattern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestPatternConfigTest {

    @Test
    fun defaults_areSmpte720p30WithHudOn() {
        val c = TestPatternConfig()
        assertEquals(TestPatternKind.SMPTE_BARS, c.kind)
        assertEquals(1280, c.width)
        assertEquals(720, c.height)
        assertEquals(30, c.fps.fps)
        assertTrue(c.hud.anyEnabled)
        assertEquals(1, c.syncIntervalSeconds)
        assertFalse(c.syncBeepEnabled)
    }

    @Test
    fun resolutions_haveExpectedDimensions() {
        assertEquals(854, TestPatternResolution.P480.width)
        assertEquals(480, TestPatternResolution.P480.height)
        assertEquals(1920, TestPatternResolution.P1080.width)
        assertEquals(1080, TestPatternResolution.P1080.height)
        assertEquals(listOf(15, 24, 30, 60), TestPatternFps.entries.map { it.fps })
    }

    @Test
    fun sanitize_normalisesLabelAndInterval() {
        val c = TestPatternConfig(customLabel = "  Moto\tG\n Play 2026 with a very long tag name ", syncIntervalSeconds = 9).sanitized()
        assertFalse(c.customLabel.contains('\n'))
        assertTrue(c.customLabel.length <= TestPatternConfig.MAX_LABEL_LENGTH)
        assertTrue(c.customLabel.startsWith("Moto"))
        assertEquals(2, c.syncIntervalSeconds)
        assertEquals(1, TestPatternConfig(syncIntervalSeconds = -3).sanitized().syncIntervalSeconds)
    }

    @Test
    fun codec_roundTripsEveryField() {
        for (kind in TestPatternKind.entries) {
            val c = TestPatternConfig(
                kind = kind,
                resolution = TestPatternResolution.P1080,
                fps = TestPatternFps.FPS_60,
                hud = HudOptions(frameCounter = false, timestamp = true, measuredFps = false, resolutionInfo = true),
                customLabel = "case=42 bench",
                syncIntervalSeconds = 2,
                syncBeepEnabled = true
            )
            assertEquals(c, TestPatternConfigCodec.decode(TestPatternConfigCodec.encode(c)))
        }
    }

    @Test
    fun codec_corruptOrMissingFallsBackToDefaults() {
        val d = TestPatternConfig()
        assertEquals(d, TestPatternConfigCodec.decode(null))
        assertEquals(d, TestPatternConfigCodec.decode(""))
        val c = TestPatternConfigCodec.decode("kind=NOPE\nresolution=P999\nfps=FAST\nhudFrame=maybe\nsyncInterval=abc\nbeep=1\ngarbage")
        assertEquals(d.kind, c.kind)
        assertEquals(d.resolution, c.resolution)
        assertEquals(d.fps, c.fps)
        assertEquals(d.hud.frameCounter, c.hud.frameCounter)
        assertEquals(d.syncIntervalSeconds, c.syncIntervalSeconds)
        assertEquals(d.syncBeepEnabled, c.syncBeepEnabled)
    }
}
