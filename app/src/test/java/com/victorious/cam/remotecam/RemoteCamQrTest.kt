package com.victorious.cam.remotecam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCamQrTest {

    @Test
    fun encodesShortTextAsVersion1WithFinderPatterns() {
        val m = RemoteCamQr.encode("hello")
        assertNotNull(m)
        m!!
        assertEquals(21, m.size)
        // Top-left finder center (3,3) is dark, separator at (7,0) is light
        assertTrue(m[3, 3])
        assertTrue(m[0, 0])
        assertFalse(m[1, 1])
        assertFalse(m[7, 0])
        // Dark module at (8, size - 8)
        assertTrue(m[8, m.size - 8])
    }

    @Test
    fun encodesRealPairingUri() {
        val payload = RemoteCamPairingPayload(
            mode = RemoteCamMode.DIRECT,
            host = "100.80.12.34",
            port = 8094,
            token = RemoteCamPairing.generateSessionToken(),
            expiresAtEpochMs = 1_766_001_800_000L,
            deviceLabel = "Moto G Play 2026"
        )
        val uri = RemoteCamPairing.encodeUri(payload)
        val matrix = RemoteCamQr.encode(uri)
        assertNotNull(matrix)
        assertTrue(matrix!!.size in 25..57)
    }

    @Test
    fun rejectsEmptyAndOversizedInput() {
        assertNull(RemoteCamQr.encode(""))
        assertNull(RemoteCamQr.encode("x".repeat(400)))
    }

    @Test
    fun reedSolomonAndFormatBitsProduceExpectedValues() {
        val ecc = RemoteCamQr.reedSolomonCompute(byteArrayOf(0x10, 0x20, 0x0C), 7)
        assertEquals(7, ecc.size)
        assertTrue(ecc.any { it.toInt() != 0 })
        // ISO/IEC 18004 format bits for EC Level L (01), mask 0 = 0x77C4
        assertEquals(0x77C4, RemoteCamQr.formatBitsForLevelL(0))
    }
}
