package com.victorious.cam.scene

import android.graphics.Bitmap
import android.graphics.Color
import com.victorious.cam.effects.FrameProcessor
import com.victorious.cam.effects.FrameProcessorChain
import com.victorious.cam.pipeline.FramePipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SceneCompositorTest {

    @Test
    fun passThrough_returnsSameInstanceWhenIdleOrDisabled() {
        val compositor = SceneCompositor(clock = { 0L })
        val input = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GREEN)
        }

        // Default empty scene passes through untouched
        val out1 = compositor.process(input)
        assertSame(input, out1)

        // Disabled overlays with LIVE standby also pass through
        compositor.update(
            SceneDefinition.default()
                .addLayer(OverlayLayer.textBanner(id = "b1", title = "Hidden"))
                .copy(enabled = false)
        )
        val out2 = compositor.process(input)
        assertSame(input, out2)
        assertFalse(input.isRecycled)
    }

    @Test
    fun overlays_compositeAllThreeLayerKindsWithoutMutatingInput() {
        val customLogo = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        val compositor = SceneCompositor(
            loadImage = { uri -> if (uri == "content://logo") customLogo else null },
            clock = { 0L }
        )
        compositor.update(
            SceneDefinition.default()
                .addLayer(OverlayLayer.textBanner(id = "b1", title = "VictorCam", subtitle = "Demo"))
                .addLayer(OverlayLayer.clockWatermark(id = "c1", handleText = "@victor"))
                .addLayer(OverlayLayer.imageBadge(id = "i1", imageUri = "content://logo"))
                .addLayer(OverlayLayer.imageBadge(id = "i2", imageUri = null, x = 0.5f, y = 0.1f))
        )

        val input = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        val out = compositor.process(input)

        assertNotSame(input, out)
        assertEquals(320, out.width)
        assertEquals(180, out.height)
        assertFalse(input.isRecycled)
        assertEquals(Color.BLUE, input.getPixel(10, 10))
    }

    @Test
    fun standby_replacesLiveFrameAndReturnsToLiveCleanly() {
        val compositor = SceneCompositor(clock = { 60_000L })
        val liveInput = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }

        compositor.update(
            SceneDefinition.default().withStandby(StandbyTemplate.PRIVACY_HOLD, nowMs = 60_000L)
        )
        val standbyFrame = compositor.process(liveInput)
        assertNotSame(liveInput, standbyFrame)
        assertEquals(320, standbyFrame.width)
        assertEquals(180, standbyFrame.height)
        // Corner pixel should be dark stand-by background, not white live frame
        val cornerPixel = standbyFrame.getPixel(2, 2)
        assertTrue("Expected dark stand-by pixel, got $cornerPixel", Color.red(cornerPixel) < 60)
        assertFalse(liveInput.isRecycled)

        // Switching back to LIVE restores pass-through immediately
        compositor.update(compositor.scene.value.withStandby(StandbyTemplate.LIVE))
        val backToLive = compositor.process(liveInput)
        assertSame(liveInput, backToLive)
    }

    @Test
    fun clockWatermark_invalidPatternFallsBackSafely() {
        val layer = OverlayLayer.clockWatermark(
            id = "bad_pat",
            handleText = "@demo",
            timePattern = "not-a-valid-pattern-%%%-[["
        )
        val formatted = SceneCompositor.formatClockWatermarkText(layer, 0L)
        assertTrue(formatted.contains("@demo"))
        assertTrue(formatted.contains(":"))
    }

    @Test
    fun renderPreview_worksWithAndWithoutBaseFrame() {
        val compositor = SceneCompositor(clock = { 0L })
        compositor.update(
            SceneDefinition.default()
                .addLayer(OverlayLayer.textBanner(id = "b1", title = "Preview"))
        )
        val noBase = compositor.renderPreview(320, 180, null)
        assertEquals(320, noBase.width)
        assertEquals(180, noBase.height)

        val base = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.DKGRAY)
        }
        val withBase = compositor.renderPreview(320, 180, base)
        assertEquals(320, withBase.width)
        assertEquals(180, withBase.height)

        compositor.update(compositor.scene.value.withStandby(StandbyTemplate.STARTING_SOON, nowMs = 0L))
        val standbyPreview = compositor.renderPreview(320, 180, base)
        assertEquals(320, standbyPreview.width)
        assertEquals(180, standbyPreview.height)
    }

    @Test
    fun framePipeline_chainsUpstreamProcessorWithSceneCompositor() {
        val pipeline = FramePipeline(width = 160, height = 90)
        var upstreamCalls = 0
        val upstream = FrameProcessor { bmp ->
            upstreamCalls++
            bmp.copy(Bitmap.Config.ARGB_8888, true).also { it.eraseColor(Color.MAGENTA) }
        }
        val compositor = SceneCompositor(clock = { 0L })
        pipeline.frameProcessor = FrameProcessorChain(listOf(upstream, compositor))

        val input = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.YELLOW)
        }
        pipeline.pushBitmap(input)
        assertEquals(1, upstreamCalls)
        val first = pipeline.latestFrame()
        assertNotNull(first)
        assertEquals(Color.MAGENTA, first!!.getPixel(5, 5))

        // Engage BRB stand-by and reprocess
        compositor.update(SceneDefinition.default().withStandby(StandbyTemplate.BRB))
        assertTrue(pipeline.reprocess())
        val afterStandby = pipeline.latestFrame()
        assertNotNull(afterStandby)
        assertTrue(Color.red(afterStandby!!.getPixel(2, 2)) < 60)
    }
}
