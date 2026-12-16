package com.victorious.cam.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FitMathTest {
    @Test
    fun centerCropWideSourceIntoNarrowTarget() {
        // 1920x1080 into a square: crop the middle 1080x1080.
        assertEquals(PixelRect(420, 0, 1500, 1080), FitMath.centerCrop(1920, 1080, 500, 500))
    }

    @Test
    fun centerCropTallSourceIntoWideTarget() {
        // Portrait camera 720x1280 into 16:9: keep full width, middle 405 rows.
        assertEquals(PixelRect(0, 437, 720, 842), FitMath.centerCrop(720, 1280, 1280, 720))
    }

    @Test
    fun centerCropSameAspectIsWholeSource() {
        assertEquals(PixelRect(0, 0, 640, 360), FitMath.centerCrop(640, 360, 1280, 720))
    }

    @Test
    fun fitInsidePillarboxes() {
        val r = FitMath.fitInside(720, 1280, PixelRect(0, 0, 1280, 720))
        assertEquals(405, r.width)
        assertEquals(720, r.height)
        assertEquals((1280 - 405) / 2, r.left)
    }

    @Test
    fun fitInsideHonoursOffset() {
        val r = FitMath.fitInside(100, 100, PixelRect(100, 50, 300, 150))
        assertEquals(PixelRect(150, 50, 250, 150), r)
    }

    @Test
    fun dstToSrcFillMapsThroughCrop() {
        val p = FitMath.dstToSrc(0f, 0.5f, 1920, 1080, 500, 500, ScaleMode.FILL)!!
        assertEquals(420f / 1920f, p.first, 1e-4f)
        assertEquals(0.5f, p.second, 1e-4f)
    }

    @Test
    fun dstToSrcFitRejectsBars() {
        assertNull(FitMath.dstToSrc(0.05f, 0.5f, 720, 1280, 1280, 720, ScaleMode.FIT))
        val centre = FitMath.dstToSrc(0.5f, 0.5f, 720, 1280, 1280, 720, ScaleMode.FIT)
        assertNotNull(centre)
        assertEquals(0.5f, centre!!.first, 0.01f)
        assertEquals(0.5f, centre.second, 0.01f)
    }
}
