package com.victorious.cam.controller

import com.victorious.cam.feed.FeedSourceKind
import com.victorious.cam.overlay.OverlayConfig
import com.victorious.cam.overlay.OverlayPosition
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresetSettingsTest {
    @Test
    fun sourceSettingsKeepOnlyTheFieldForTheKind() {
        val f = SourceFields("content://a.mp4", "rtsp://cam", "1,2,3,4")
        assertEquals(
            mapOf("source.kind" to "NETWORK_STREAM", "source.url" to "rtsp://cam"),
            SourceSettings.toMap(FeedSourceKind.NETWORK_STREAM, f)
        )
        assertEquals(
            mapOf("source.kind" to "SCREEN_REGION", "source.crop" to "1,2,3,4"),
            SourceSettings.toMap(FeedSourceKind.SCREEN_REGION, f)
        )
        assertEquals(
            mapOf("source.kind" to "IMAGE", "source.uri" to "content://a.mp4"),
            SourceSettings.toMap(FeedSourceKind.IMAGE, f)
        )
        assertEquals(mapOf("source.kind" to "SCRCPY_CAMERA"), SourceSettings.toMap(FeedSourceKind.SCRCPY_CAMERA, f))
    }

    @Test
    fun sourceKindParsingIsStrict() {
        assertEquals(FeedSourceKind.LOOPING_CLIP, SourceSettings.kindOf(mapOf("source.kind" to "LOOPING_CLIP")))
        assertNull(SourceSettings.kindOf(mapOf("source.kind" to "HOLOGRAM")))
        assertNull(SourceSettings.kindOf(emptyMap()))
    }

    @Test
    fun absentFieldsKeepCurrentValues() {
        val cur = SourceFields("m", "n", "c")
        assertEquals(cur, SourceSettings.fieldsFrom(emptyMap(), cur))
        assertEquals(cur.copy(mediaUri = "new"), SourceSettings.fieldsFrom(mapOf("source.uri" to "new"), cur))
    }

    @Test
    fun overlayRoundTrips() {
        val c = OverlayConfig(
            textEnabled = true, text = "Demo = 1", textPosition = OverlayPosition.CENTER, textOpacity = 0.5f,
            logoEnabled = true, logoUri = "content://logo.png", logoPosition = OverlayPosition.TOP_RIGHT, logoOpacity = 0.25f,
            timestampEnabled = true, timestampPosition = OverlayPosition.BOTTOM_RIGHT, timestampOpacity = 0.75f,
            timestampPattern = "HH:mm"
        )
        assertEquals(c, OverlaySettings.fromMap(OverlaySettings.toMap(c)))
    }

    @Test
    fun overlayBadValuesFallBackToBase() {
        val base = OverlayConfig(textOpacity = 0.4f, timestampPattern = "HH:mm")
        val got = OverlaySettings.fromMap(
            mapOf(
                "overlay.text.opacity" to "7",
                "overlay.text.position" to "NOWHERE",
                "overlay.text.enabled" to "maybe",
                "overlay.timestamp.pattern" to "  "
            ),
            base
        )
        assertEquals(base, got)
    }

    @Test
    fun overlayWithoutLogoClearsOldLogoUri() {
        val base = OverlayConfig(logoEnabled = true, logoUri = "content://old.png")
        val saved = OverlaySettings.toMap(OverlayConfig(logoEnabled = false))
        assertNull(OverlaySettings.fromMap(saved, base).logoUri)
    }

    private class Fake(override val namespace: String, val out: Map<String, String>) : PresetSettingsProvider {
        var restored: Map<String, String>? = null
        override fun capture() = out
        override suspend fun restore(values: Map<String, String>) { restored = values }
    }

    @Test
    fun captureDropsKeysOutsideTheProvidersNamespace() {
        val effects = Fake("effects", mapOf("effects.blur" to "1", "source.kind" to "HIJACK"))
        val got = PresetSettings.capture(listOf(Fake("source", mapOf("source.kind" to "IMAGE")), effects))
        assertEquals(mapOf("source.kind" to "IMAGE", "effects.blur" to "1"), got)
    }

    @Test
    fun restoreGivesEachProviderOnlyItsOwnKeysAndSkipsEmptyOnes() = runBlocking {
        val a = Fake("source", emptyMap())
        val b = Fake("effects", emptyMap())
        val c = Fake("stream", emptyMap())
        PresetSettings.restore(listOf(a, b, c), mapOf("source.kind" to "IMAGE", "effects.blur" to "2", "sourcex.nope" to "1"))
        assertEquals(mapOf("source.kind" to "IMAGE"), a.restored)
        assertEquals(mapOf("effects.blur" to "2"), b.restored)
        assertNull(c.restored)
    }

    @Test
    fun registryReplacesProvidersWithTheSameNamespace() {
        PresetSettingsRegistry.register(Fake("zz1", emptyMap()))
        PresetSettingsRegistry.register(Fake("zz1", mapOf("zz1.k" to "v")))
        try {
            assertEquals(1, PresetSettingsRegistry.all().count { it.namespace == "zz1" })
        } finally {
            PresetSettingsRegistry.unregister("zz1")
        }
        assertEquals(0, PresetSettingsRegistry.all().count { it.namespace == "zz1" })
    }
}
