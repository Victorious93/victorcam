package com.victorious.cam.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureMathTest {

    @Test
    fun sampleSize_keepsAtLeastHalfOfMaxEdge() {
        assertEquals(1, CaptureMath.sampleSize(4000, 3000, 4096))
        assertEquals(1, CaptureMath.sampleSize(8191, 100, 4096))
        assertEquals(2, CaptureMath.sampleSize(8192, 6144, 4096))
        assertEquals(4, CaptureMath.sampleSize(16384, 12288, 4096))
        assertEquals(2, CaptureMath.sampleSize(640, 480, 320))
    }

    @Test
    fun sampleSize_badInputIsOne() {
        assertEquals(1, CaptureMath.sampleSize(0, 100, 4096))
        assertEquals(1, CaptureMath.sampleSize(100, -1, 4096))
        assertEquals(1, CaptureMath.sampleSize(100, 100, 0))
    }

    @Test
    fun fitWithin_keepsAspectAndNeverUpscales() {
        assertEquals(CaptureMath.Size(320, 180), CaptureMath.fitWithin(1280, 720, 320))
        assertEquals(CaptureMath.Size(180, 320), CaptureMath.fitWithin(720, 1280, 320))
        assertEquals(CaptureMath.Size(200, 100), CaptureMath.fitWithin(200, 100, 320))
        assertEquals(CaptureMath.Size(320, 1), CaptureMath.fitWithin(10000, 10, 320))
        assertEquals(CaptureMath.Size(1, 1), CaptureMath.fitWithin(0, 0, 320))
    }

    @Test
    fun rotationForExif_mapsAllOrientations() {
        assertEquals(0, CaptureMath.rotationForExif(0))
        assertEquals(0, CaptureMath.rotationForExif(1))
        assertEquals(0, CaptureMath.rotationForExif(2))
        assertEquals(180, CaptureMath.rotationForExif(3))
        assertEquals(180, CaptureMath.rotationForExif(4))
        assertEquals(90, CaptureMath.rotationForExif(5))
        assertEquals(90, CaptureMath.rotationForExif(6))
        assertEquals(270, CaptureMath.rotationForExif(7))
        assertEquals(270, CaptureMath.rotationForExif(8))
        assertEquals(0, CaptureMath.rotationForExif(99))
    }

    @Test
    fun videoExtension_fromMime() {
        assertEquals("mp4", CaptureMath.videoExtension("video/mp4"))
        assertEquals("webm", CaptureMath.videoExtension("VIDEO/WEBM"))
        assertEquals("mkv", CaptureMath.videoExtension("video/x-matroska"))
        assertEquals("3gp", CaptureMath.videoExtension("video/3gpp"))
        assertEquals("mov", CaptureMath.videoExtension("video/quicktime"))
        assertEquals("mp4", CaptureMath.videoExtension(null))
    }

    @Test
    fun staleFiles_onlyOlderThanMaxAge() {
        val now = 10_000_000L
        val files = mapOf("old.jpg" to now - 90_000L, "fresh.jpg" to now - 10L, "edge.mp4" to now - 60_000L)
        assertEquals(listOf("old.jpg"), CaptureMath.staleFiles(files, now, 60_000L))
        assertEquals(emptyList<String>(), CaptureMath.staleFiles(emptyMap(), now, 1L))
    }
}
