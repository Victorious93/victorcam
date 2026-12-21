package com.victorious.cam.remotecam

import com.victorious.cam.streamout.preview.LanAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCamPairingTest {

    private val now = 1_766_000_000_000L
    private val future = now + 15 * 60 * 1000L
    private val validToken = "AbCdEfGhIjKlMnOpQrStUvWx01234567"

    @Test
    fun directUriRoundTrip() {
        val payload = RemoteCamPairingPayload(
            mode = RemoteCamMode.DIRECT,
            host = "192.168.1.42",
            port = 8094,
            token = validToken,
            expiresAtEpochMs = future,
            deviceLabel = "Moto G Play"
        )
        val uri = RemoteCamPairing.encodeUri(payload)
        assertTrue(uri.startsWith("victorcam://pair?"))
        val decoded = RemoteCamPairing.decode(uri, nowMs = now)
        assertTrue(decoded is PairingDecodeResult.Valid)
        assertEquals(payload, (decoded as PairingDecodeResult.Valid).payload)
    }

    @Test
    fun relayJsonRoundTrip() {
        val payload = RemoteCamPairingPayload(
            mode = RemoteCamMode.RELAY,
            host = "",
            port = 0,
            token = validToken,
            relayPullUrl = "srt://100.64.1.10:8890?streamid=read:live/cam",
            expiresAtEpochMs = future,
            deviceLabel = "OnePlus 7T"
        )
        val json = RemoteCamPairing.encodeJson(payload)
        val decoded = RemoteCamPairing.decode(json, nowMs = now)
        assertTrue(decoded is PairingDecodeResult.Valid)
        assertEquals(payload, (decoded as PairingDecodeResult.Valid).payload)
    }

    @Test
    fun rejectsExpiredPairingCode() {
        val payload = RemoteCamPairingPayload(
            mode = RemoteCamMode.DIRECT,
            host = "10.0.0.5",
            port = 8094,
            token = validToken,
            expiresAtEpochMs = now - 1L
        )
        val uri = RemoteCamPairing.encodeUri(payload)
        val decoded = RemoteCamPairing.decode(uri, nowMs = now)
        assertTrue(decoded is PairingDecodeResult.Invalid)
        assertTrue((decoded as PairingDecodeResult.Invalid).reason.contains("expired", ignoreCase = true))
    }

    @Test
    fun rejectsMalformedAndShortTokenAndBadPort() {
        assertTrue(RemoteCamPairing.decode("", now) is PairingDecodeResult.Invalid)
        assertTrue(RemoteCamPairing.decode("https://example.com", now) is PairingDecodeResult.Invalid)
        assertTrue(
            RemoteCamPairing.decode("victorcam://pair?v=1&m=direct&h=192.168.1.2&p=8094&t=short&e=$future", now)
                is PairingDecodeResult.Invalid
        )
        assertTrue(
            RemoteCamPairing.decode("victorcam://pair?v=1&m=direct&h=192.168.1.2&p=99999&t=$validToken&e=$future", now)
                is PairingDecodeResult.Invalid
        )
        assertTrue(
            RemoteCamPairing.decode("victorcam://pair?v=9&m=direct&h=192.168.1.2&p=8094&t=$validToken&e=$future", now)
                is PairingDecodeResult.Invalid
        )
    }

    @Test
    fun constantTimeTokenComparison() {
        val tok = RemoteCamPairing.generateSessionToken()
        assertTrue(tok.length >= 24)
        assertTrue(RemoteCamPairing.constantTimeEquals(tok, tok))
        assertFalse(RemoteCamPairing.constantTimeEquals(tok, tok.dropLast(1) + if (tok.last() == 'a') 'b' else 'a'))
        assertFalse(RemoteCamPairing.constantTimeEquals(tok, tok.dropLast(1)))
        assertFalse(RemoteCamPairing.constantTimeEquals(tok, null))
        assertFalse(RemoteCamPairing.constantTimeEquals("", ""))
    }

    @Test
    fun relayUrlValidationAndDerivation() {
        assertNull(RemoteCamPairing.validateRelayUrl("srt://100.64.0.5:8890?streamid=read:live/cam"))
        assertNull(RemoteCamPairing.validateRelayUrl("rtsp://192.168.1.20:8554/live/cam"))
        assertNull(RemoteCamPairing.validateRelayUrl("rtmp://relay.example.com/live/key"))
        assertNotNull(RemoteCamPairing.validateRelayUrl("file:///etc/passwd"))
        assertNotNull(RemoteCamPairing.validateRelayUrl("javascript:alert(1)"))
        assertNotNull(RemoteCamPairing.validateRelayUrl("rtsp://host with space/path"))

        assertEquals(
            "srt://100.64.0.5:8890?streamid=read:live/cam",
            RemoteCamPairing.deriveRelayPullUrl("srt://100.64.0.5:8890?streamid=publish:live/cam")
        )
    }

    @Test
    fun redactsCredentialsAndTokens() {
        val raw = "rtsp://alice:supersecret@192.168.1.20:8554/live/cam?passphrase=mysecretpass&t=$validToken"
        val redacted = RemoteCamPairing.redactUrl(raw)
        assertFalse(redacted.contains("supersecret"))
        assertFalse(redacted.contains("mysecretpass"))
        assertFalse(redacted.contains(validToken))
        assertTrue(redacted.contains("***@"))
        assertTrue(redacted.contains("passphrase=***"))
        assertTrue(redacted.contains("t=***"))
    }

    @Test
    fun networkAddressPrefersMeshAndWifiAndSkipsLoopback() {
        val candidates = listOf(
            LanAddress.Candidate("lo", "127.0.0.1", isLoopback = true, isUp = true),
            LanAddress.Candidate("wlan0", "192.168.1.55", isLoopback = false, isUp = true),
            LanAddress.Candidate("tailscale0", "100.80.12.34", isLoopback = false, isUp = true),
            LanAddress.Candidate("rmnet0", "172.58.1.9", isLoopback = false, isUp = true), // public cellular
            LanAddress.Candidate("eth0", "10.0.0.12", isLoopback = false, isUp = false) // down
        )
        val found = RemoteCamNetworkAddress.discover(candidates)
        assertEquals(2, found.size)
        assertEquals("100.80.12.34", found[0].address)
        assertEquals(RemoteCamNetworkAddress.InterfaceKind.MESH, found[0].kind)
        assertEquals("192.168.1.55", found[1].address)
        assertEquals(RemoteCamNetworkAddress.InterfaceKind.WIFI, found[1].kind)
    }
}
