package com.victorious.cam.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SceneLayoutTest {
    private val w = 1280
    private val h = 720
    private val window = PipWindow(left = 0.6f, top = 0.5f, widthFraction = 0.3f, aspect = 16f / 9f)

    @Test
    fun rolesSwapAndLoneLayerFills() {
        val cfg = TwoLayerSceneConfig(windowLayer = SceneLayer.A)
        assertEquals(SceneLayer.B to SceneLayer.A, SceneLayout.roles(cfg, hasA = true, hasB = true))
        assertEquals(SceneLayer.A to SceneLayer.B, SceneLayout.roles(cfg.swapped(), hasA = true, hasB = true))
        assertEquals(SceneLayer.A to null, SceneLayout.roles(cfg, hasA = true, hasB = false))
        assertEquals(SceneLayer.B to null, SceneLayout.roles(cfg, hasA = false, hasB = true))
        assertEquals(null to null, SceneLayout.roles(cfg, hasA = false, hasB = false))
        assertEquals(SceneLayer.B to null, SceneLayout.roles(cfg.copy(showWindow = false), hasA = true, hasB = true))
    }

    @Test
    fun hitInsideWindowMapsToWindowLayer() {
        val cfg = TwoLayerSceneConfig(window = window, windowLayer = SceneLayer.A)
        val c = window.clamped(w, h)
        val u = c.left + c.widthFraction / 2f
        val v = c.top + c.heightFraction(w, h) / 2f
        val hit = SceneLayout.hitTest(u, v, cfg, w, h, sizeA = 1280 to 720, sizeB = 1280 to 720)!!
        assertEquals(SceneLayer.A, hit.layer)
        assertEquals(0.5f, hit.x, 0.01f)
        assertEquals(0.5f, hit.y, 0.01f)
    }

    @Test
    fun hitOutsideWindowMapsToBase() {
        val cfg = TwoLayerSceneConfig(window = window, windowLayer = SceneLayer.A)
        val hit = SceneLayout.hitTest(0.1f, 0.1f, cfg, w, h, sizeA = 1280 to 720, sizeB = 1280 to 720)!!
        assertEquals(SceneLayer.B, hit.layer)
        assertEquals(0.1f, hit.x, 0.01f)
    }

    @Test
    fun loneCameraFillsSoAnyTapHitsIt() {
        val cfg = TwoLayerSceneConfig(window = window, windowLayer = SceneLayer.A)
        val hit = SceneLayout.hitTest(0.1f, 0.1f, cfg, w, h, sizeA = 720 to 1280, sizeB = null)!!
        assertEquals(SceneLayer.A, hit.layer)
        // Portrait source filled into 16:9: x maps 1:1, y maps into the centre band.
        assertEquals(0.1f, hit.x, 0.01f)
        assertEquals((437f + 0.1f * 405f) / 1280f, hit.y, 0.01f)
    }

    @Test
    fun noFramesNoHit() {
        assertNull(SceneLayout.hitTest(0.5f, 0.5f, TwoLayerSceneConfig(), w, h, null, null))
    }

    @Test
    fun frameIntervalClamped() {
        assertEquals(33L, TwoLayerSceneConfig(fps = 30).frameIntervalMs)
        assertEquals(16L, TwoLayerSceneConfig(fps = 500).frameIntervalMs)
        assertEquals(1000L, TwoLayerSceneConfig(fps = 0).frameIntervalMs)
    }
}
