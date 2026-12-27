package com.victorious.cam.scene

import com.victorious.cam.controller.PresetSettings
import com.victorious.cam.controller.PresetSettingsProvider
import com.victorious.cam.controller.PresetSettingsRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneModelsAndCodecTest {

    @Test
    fun layerCrud_addUpdateToggleRemove() {
        var scene = SceneDefinition.default()
        scene = scene.addLayer(OverlayLayer.textBanner(id = "b1", title = "Intro", subtitle = "Demo"))
        scene = scene.addLayer(OverlayLayer.clockWatermark(id = "c1", handleText = "@alex"))
        assertEquals(2, scene.layers.size)
        assertEquals(listOf("b1", "c1"), scene.orderedLayers().map { it.id })

        scene = scene.updateLayer("b1") { it.copy(title = "Updated Title", opacity = 0.5f) }
        assertEquals("Updated Title", scene.layers.first { it.id == "b1" }.title)
        assertEquals(0.5f, scene.layers.first { it.id == "b1" }.opacity, 0.001f)

        scene = scene.toggleLayerVisibility("c1")
        assertFalse(scene.layers.first { it.id == "c1" }.visible)
        assertEquals(listOf("b1"), scene.visibleOrderedLayers().map { it.id })

        scene = scene.removeLayer("b1")
        assertEquals(listOf("c1"), scene.layers.map { it.id })
    }

    @Test
    fun zOrder_sortingAndMoveUpDown() {
        var scene = SceneDefinition(
            layers = listOf(
                OverlayLayer.textBanner(id = "a", zOrder = 5),
                OverlayLayer.clockWatermark(id = "b", zOrder = 1),
                OverlayLayer.imageBadge(id = "c", zOrder = 3)
            )
        )
        assertEquals(listOf("b", "c", "a"), scene.orderedLayers().map { it.id })

        // Move bottom layer up once
        scene = scene.moveLayerUp("b")
        assertEquals(listOf("c", "b", "a"), scene.orderedLayers().map { it.id })

        // Move top layer up (no-op at boundary)
        scene = scene.moveLayerUp("a")
        assertEquals(listOf("c", "b", "a"), scene.orderedLayers().map { it.id })

        // Move top layer down once
        scene = scene.moveLayerDown("a")
        assertEquals(listOf("c", "a", "b"), scene.orderedLayers().map { it.id })

        // Move bottom layer down (no-op at boundary)
        scene = scene.moveLayerDown("c")
        assertEquals(listOf("c", "a", "b"), scene.orderedLayers().map { it.id })
    }

    @Test
    fun clamping_enforcesNormalizedBounds() {
        val raw = OverlayLayer(
            id = "",
            kind = OverlayLayerKind.TEXT_BANNER,
            label = "",
            x = -0.4f,
            y = 1.9f,
            scale = 9.0f,
            opacity = 1.5f,
            pillOpacity = -0.2f,
            timePattern = "   ",
            cornerRadiusDp = 120f
        ).clamped()

        assertEquals("layer_0", raw.id)
        assertEquals("Lower Third", raw.label)
        assertEquals(0f, raw.x, 0.0001f)
        assertEquals(1f, raw.y, 0.0001f)
        assertEquals(OverlayLayer.MAX_SCALE, raw.scale, 0.0001f)
        assertEquals(1f, raw.opacity, 0.0001f)
        assertEquals(0f, raw.pillOpacity, 0.0001f)
        assertEquals(OverlayLayer.DEFAULT_TIME_PATTERN, raw.timePattern)
        assertEquals(OverlayLayer.MAX_CORNER_RADIUS_DP, raw.cornerRadiusDp, 0.0001f)

        val tiny = raw.copy(scale = 0.01f, opacity = -1f).clamped()
        assertEquals(OverlayLayer.MIN_SCALE, tiny.scale, 0.0001f)
        assertEquals(0f, tiny.opacity, 0.0001f)
    }

    @Test
    fun clockWatermark_cornerAnchorResolution() {
        val tl = OverlayLayer.clockWatermark(id = "c", corner = CornerAnchor.TOP_LEFT)
        val br = tl.copy(corner = CornerAnchor.BOTTOM_RIGHT)
        val custom = tl.copy(corner = CornerAnchor.CUSTOM, x = 0.42f, y = 0.61f)

        assertEquals(0.04f to 0.05f, tl.resolvedAnchor())
        assertEquals(0.96f to 0.93f, br.resolvedAnchor())
        assertEquals(0.42f to 0.61f, custom.resolvedAnchor())
    }

    @Test
    fun standbyTemplates_defaultsAndOverrides() {
        val brb = StandbyScene(template = StandbyTemplate.BRB)
        assertTrue(brb.isStandbyActive)
        assertEquals("BE RIGHT BACK", brb.resolvedHeadline())
        assertTrue(brb.resolvedSubtitle().isNotBlank())
        assertNull(brb.formatCountdown(1000L))

        val privacy = StandbyScene(template = StandbyTemplate.PRIVACY_HOLD)
        assertEquals("PRIVACY HOLD", privacy.resolvedHeadline())
        assertNull(privacy.formatCountdown(1000L))

        val custom = StandbyScene(
            template = StandbyTemplate.CUSTOM,
            headline = "Demo Paused",
            subtitle = "Back shortly",
            countdownSeconds = 90,
            countdownStartedAtMs = 10_000L
        )
        assertEquals("Demo Paused", custom.resolvedHeadline())
        assertEquals("Back shortly", custom.resolvedSubtitle())
        assertEquals("01:00", custom.formatCountdown(40_000L))
    }

    @Test
    fun standbyCountdown_formattingAndClamping() {
        val starting = StandbyScene(
            template = StandbyTemplate.STARTING_SOON,
            countdownSeconds = 3665,
            countdownStartedAtMs = 1_000_000L
        )
        assertEquals("1:01:05", starting.formatCountdown(1_000_000L))
        assertEquals("1:00:05", starting.formatCountdown(1_060_000L))
        // Elapsed past duration clamps to 00:00
        assertEquals("00:00", starting.formatCountdown(10_000_000L))

        // withStandby starts countdown for STARTING_SOON and clears on LIVE
        val scene = SceneDefinition.default().withStandby(StandbyTemplate.STARTING_SOON, nowMs = 50_000L)
        assertEquals(StandbyTemplate.STARTING_SOON, scene.standby.template)
        assertEquals(50_000L, scene.standby.countdownStartedAtMs)
        assertEquals("04:30", scene.standby.formatCountdown(80_000L))

        val backLive = scene.withStandby(StandbyTemplate.LIVE, nowMs = 90_000L)
        assertFalse(backLive.standby.isStandbyActive)
        assertEquals(0L, backLive.standby.countdownStartedAtMs)
    }

    @Test
    fun hasActiveOutput_respectsMasterToggleVisibilityAndStandby() {
        val empty = SceneDefinition.default()
        assertFalse(empty.hasActiveOutput())

        val withHidden = empty.addLayer(OverlayLayer.textBanner(id = "b1").copy(visible = false))
        assertFalse(withHidden.hasActiveOutput())

        val withVisible = empty.addLayer(OverlayLayer.textBanner(id = "b1"))
        assertTrue(withVisible.hasActiveOutput())
        assertFalse(withVisible.copy(enabled = false).hasActiveOutput())

        // Stand-by overrides even when overlays are disabled
        val standbyOnly = withVisible.copy(enabled = false).withStandby(StandbyTemplate.BRB)
        assertTrue(standbyOnly.hasActiveOutput())
    }

    @Test
    fun codec_mapRoundTripPreservesAllFields() {
        val original = SceneDefinition(
            name = "Stream Night",
            enabled = true,
            layers = listOf(
                OverlayLayer.textBanner(
                    id = "banner_1",
                    title = "VictorCam Studio",
                    subtitle = "Live Tech Demo",
                    x = 0.08f,
                    y = 0.78f,
                    accentColorArgb = SceneColors.MAGENTA,
                    zOrder = 0
                ).copy(scale = 1.25f, opacity = 0.85f, pillOpacity = 0.65f),
                OverlayLayer.clockWatermark(
                    id = "clock_1",
                    handleText = "@victorious",
                    timePattern = "h:mm a",
                    showClock = true,
                    corner = CornerAnchor.BOTTOM_LEFT,
                    zOrder = 1
                ),
                OverlayLayer.imageBadge(
                    id = "badge_1",
                    imageUri = "content://media/external/images/42",
                    x = 0.82f,
                    y = 0.06f,
                    scale = 0.9f,
                    opacity = 0.95f,
                    zOrder = 2
                ).copy(cornerRadiusDp = 24f)
            ),
            standby = StandbyScene(
                template = StandbyTemplate.STARTING_SOON,
                headline = "GOING LIVE",
                subtitle = "Hold tight",
                countdownSeconds = 180,
                countdownStartedAtMs = 123456789L,
                showLogoRing = false,
                customLogoUri = "content://media/logo.png"
            )
        )

        val encoded = SceneCodec.encodeToMap(original)
        assertTrue(encoded.keys.all { it.startsWith("${SceneCodec.NAMESPACE}.") })

        val decoded = SceneCodec.decodeFromMap(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun codec_jsonRoundTripHandlesEscapesAndMalformedFallback() {
        val scene = SceneDefinition(
            name = "Quotes \"Test\" \\ Line",
            layers = listOf(
                OverlayLayer.textBanner(
                    id = "b1",
                    title = "Hello \"World\"",
                    subtitle = "Line1\nLine2"
                )
            ),
            standby = StandbyScene(template = StandbyTemplate.PRIVACY_HOLD)
        )
        val json = SceneCodec.toJson(scene)
        val restored = SceneCodec.fromJson(json)
        assertEquals(scene, restored)

        val fallback = SceneDefinition(name = "Safe Fallback")
        assertEquals(fallback, SceneCodec.fromJson("not valid json", fallback))
    }

    @Test
    fun presetSettingsRegistry_roundTripsSceneComposerNamespace() = runTest {
        var holder = SceneDefinition.default()
            .addLayer(OverlayLayer.textBanner(id = "b1", title = "Preset Banner"))
            .withStandby(StandbyTemplate.BRB)

        val provider = object : PresetSettingsProvider {
            override val namespace: String = SceneCodec.NAMESPACE
            override fun capture(): Map<String, String> = SceneCodec.encodeToMap(holder)
            override suspend fun restore(values: Map<String, String>) {
                holder = SceneCodec.decodeFromMap(values, holder)
            }
        }

        PresetSettingsRegistry.register(provider)
        try {
            val captured = PresetSettings.capture(PresetSettingsRegistry.all())
            assertTrue(captured.containsKey(SceneCodec.KEY_STANDBY_TEMPLATE))
            assertEquals("BRB", captured[SceneCodec.KEY_STANDBY_TEMPLATE])

            // Mutate current state, then restore from captured preset
            val expected = holder
            holder = SceneDefinition.default()
            PresetSettings.restore(PresetSettingsRegistry.all(), captured)
            assertEquals(expected, holder)
        } finally {
            PresetSettingsRegistry.unregister(SceneCodec.NAMESPACE)
        }
    }
}
