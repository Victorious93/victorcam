package com.victorious.cam.effects

import android.graphics.Bitmap
import android.graphics.Color
import com.victorious.cam.pipeline.FramePipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class EffectsPipelineTest {
    private fun bmp(color: Int = Color.RED) = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private class Counting : FrameProcessor {
        val calls = AtomicInteger()
        override fun process(input: Bitmap): Bitmap {
            calls.incrementAndGet()
            return Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        }
    }

    @Test
    fun processorRunsOncePerPushAndNotOnComposited() {
        val pipe = FramePipeline(32, 18)
        val p = Counting()
        pipe.frameProcessor = p
        pipe.pushBitmap(bmp())
        assertEquals(1, p.calls.get())
        assertEquals(Color.GREEN, pipe.latestFrame()!!.getPixel(1, 1))
        pipe.pushComposited(bmp(Color.BLUE))
        assertEquals(1, p.calls.get())
        assertEquals(Color.BLUE, pipe.latestFrame()!!.getPixel(1, 1))
    }

    @Test
    fun reprocessUsesLastRawFrame() {
        val pipe = FramePipeline(32, 18)
        assertFalse(pipe.reprocess())
        val p = Counting()
        pipe.frameProcessor = p
        assertFalse(pipe.reprocess())
        pipe.pushBitmap(bmp())
        assertTrue(pipe.reprocess())
        assertEquals(2, p.calls.get())
        pipe.frameProcessor = null
        assertFalse(pipe.reprocess())
    }

    @Test
    fun throwingProcessorFallsBackToSource() {
        val pipe = FramePipeline(32, 18)
        pipe.frameProcessor = FrameProcessor { error("boom") }
        pipe.pushBitmap(bmp(Color.RED))
        assertEquals(Color.RED, pipe.latestFrame()!!.getPixel(2, 2))
    }

    @Test
    fun chainRecyclesIntermediates() {
        val made = ArrayList<Bitmap>()
        val stage = FrameProcessor { input -> bmp().also { made += it; assertFalse(input.isRecycled) } }
        val input = bmp()
        val out = FrameProcessorChain(listOf(stage, FrameProcessor.IDENTITY, stage)).process(input)
        assertFalse(input.isRecycled)
        assertTrue(made[0].isRecycled)
        assertSame(made[1], out)
        assertFalse(out.isRecycled)
    }

    @Test
    fun identityConfigPassesSameBitmap() {
        val proc = EffectsProcessor(segmenterFactory = { error("unused") })
        val input = bmp()
        assertSame(input, proc.process(input))
        proc.update(EffectsConfig(enabled = false, zoom = 3f))
        assertSame(input, proc.process(input))
    }

    @Test
    fun missingSegmenterIsReportedAndFrameStillFlows() {
        val proc = EffectsProcessor(segmenterFactory = { throw IllegalStateException("no model") })
        proc.update(EffectsConfig(enabled = true, background = BackgroundMode.BLUR))
        val input = bmp()
        val out = proc.process(input)
        assertNotNull(out)
        assertFalse(proc.status.value.backgroundReady)
        assertTrue(proc.status.value.message!!.contains("no model"))
    }

    @Test
    fun badLutIsReported() {
        val proc = EffectsProcessor(segmenterFactory = { error("unused") }, loadLut = { throw IllegalArgumentException("Missing LUT_3D_SIZE") })
        proc.update(EffectsConfig(enabled = true, lutUri = "content://x/bad.cube"))
        val input = bmp()
        assertSame(input, proc.process(input))
        assertTrue(proc.status.value.message!!.contains("LUT"))
    }

    @Test
    fun segmenterIsCalledForBackground() {
        val calls = AtomicInteger()
        val seg = object : PersonSegmenter {
            override fun segment(frame: Bitmap): SegmentationMask {
                calls.incrementAndGet()
                return SegmentationMask(4, 4, FloatArray(16) { 1f })
            }
            override fun close() {}
        }
        val proc = EffectsProcessor(segmenterFactory = { seg })
        proc.update(EffectsConfig(enabled = true, background = BackgroundMode.COLOR))
        val input = bmp()
        val out = proc.process(input)
        assertEquals(1, calls.get())
        assertEquals(input.width, out.width)
        assertTrue(proc.status.value.backgroundReady)
        assertFalse(input.isRecycled)
    }
}
