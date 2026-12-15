package com.victorious.cam.streamout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamTargetParserTest {
    private fun ok(url: String): StreamTarget {
        val r = StreamTargetParser.parse(url)
        assertTrue("expected ok for $url but got $r", r is TargetParse.Ok)
        return (r as TargetParse.Ok).target
    }

    private fun error(url: String): String {
        val r = StreamTargetParser.parse(url)
        assertTrue("expected error for $url but got $r", r is TargetParse.Error)
        return (r as TargetParse.Error).message
    }

    @Test fun rtmpDefaultsPortAndMasksKey() {
        val t = ok("rtmp://192.168.1.20/live/supersecretkey")
        assertEquals(StreamProtocol.RTMP, t.protocol)
        assertEquals(1935, t.port)
        assertEquals("rtmp://192.168.1.20/live/supersecretkey", t.encoderUrl)
        assertEquals("rtmp://192.168.1.20/live/supe****", t.displayUrl)
        assertFalse(t.displayUrl.contains("secret"))
    }

    @Test fun rtmpsDefaultsTo443() {
        val t = ok("rtmps://live.example.com/app/key123456")
        assertTrue(t.secure)
        assertEquals(443, t.port)
    }

    @Test fun rtmpNeedsAppAndKey() {
        assertTrue(error("rtmp://192.168.1.20/live").contains("app and a stream key"))
        error("rtmp://192.168.1.20")
    }

    @Test fun rtmpShortKeyFullyMasked() {
        assertEquals("rtmp://h:1936/live/****", ok("rtmp://h:1936/live/abc").displayUrl)
    }

    @Test fun rtmpQueryIsMasked() {
        val t = ok("rtmp://h/app/key12345?token=zzz")
        assertFalse(t.displayUrl.contains("zzz"))
        assertTrue(t.encoderUrl.endsWith("?token=zzz"))
    }

    @Test fun userInfoIsStrippedFromEncoderUrlAndMasked() {
        val t = ok("rtsp://bob:hunter2@10.0.0.5:8554/victorcam")
        assertEquals("bob", t.user)
        assertEquals("hunter2", t.password)
        assertEquals("rtsp://10.0.0.5:8554/victorcam", t.encoderUrl)
        assertEquals("rtsp://bob:****@10.0.0.5:8554/victorcam", t.displayUrl)
    }

    @Test fun rtspDefaultsAndNeedsPath() {
        assertEquals(554, ok("rtsp://10.0.0.5/live").port)
        assertEquals(322, ok("rtsps://10.0.0.5/live").port)
        error("rtsp://10.0.0.5")
        error("rtsp://10.0.0.5/")
    }

    @Test fun srtNeedsPort() {
        assertTrue(error("srt://192.168.1.20").contains("port"))
    }

    @Test fun srtPlainCaller() {
        val t = ok("srt://192.168.1.20:9000")
        assertEquals("srt://192.168.1.20:9000", t.encoderUrl)
        assertNull(t.srtPassphrase)
        assertNull(t.srtKeyLength)
    }

    @Test fun srtPassphraseIsSeparatedAndMasked() {
        val t = ok("srt://192.168.1.20:9000?streamid=live/cam&passphrase=correcthorse1&pbkeylen=32&latency=200")
        assertEquals("correcthorse1", t.srtPassphrase)
        assertEquals(SrtKeyLength.AES256, t.srtKeyLength)
        assertEquals("srt://192.168.1.20:9000?streamid=live/cam&latency=200", t.encoderUrl)
        assertFalse(t.displayUrl.contains("correcthorse"))
        assertTrue(t.displayUrl.contains("passphrase=****"))
    }

    @Test fun srtPassphraseDefaultsToAes128() {
        assertEquals(SrtKeyLength.AES128, ok("srt://h:9000?passphrase=0123456789").srtKeyLength)
    }

    @Test fun srtPassphraseLengthChecked() {
        error("srt://h:9000?passphrase=short")
        error("srt://h:9000?passphrase=" + "x".repeat(80))
    }

    @Test fun srtRejectsListenerMode() {
        assertTrue(error("srt://h:9000?mode=listener").contains("caller"))
        assertEquals("srt://h:9000", ok("srt://h:9000?mode=caller").encoderUrl)
    }

    @Test fun srtBadKeyLengthAndLatency() {
        error("srt://h:9000?passphrase=0123456789&pbkeylen=20")
        error("srt://h:9000?latency=5")
        error("srt://h:9000?latency=abc")
    }

    @Test fun srtRejectsUserInfo() {
        error("srt://u:p@h:9000")
    }

    @Test fun ipv6Hosts() {
        val t = ok("srt://[fe80::1]:9000")
        assertEquals("fe80::1", t.host)
        assertEquals("srt://[fe80::1]:9000", t.encoderUrl)
        error("srt://fe80::1:9000")
    }

    @Test fun rejectsJunk() {
        error("")
        error("   ")
        error("192.168.1.20:1935/live/key")
        error("http://example.com/live/key")
        error("rtmp://bad host/live/key")
        error("rtmp://-bad.example/live/key")
        error("rtmp://h:0/live/key")
        error("rtmp://h:70000/live/key")
        error("rtmp://h:abc/live/key")
        error("rtmp:///live/key")
    }

    @Test fun schemeIsCaseInsensitiveAndTrimmed() {
        assertEquals(StreamProtocol.SRT, ok("  SRT://h:9000  ").protocol)
    }

    @Test fun maskKey() {
        assertEquals("****", StreamTargetParser.maskKey("abcd"))
        assertEquals("abcd****", StreamTargetParser.maskKey("abcdefgh"))
    }
}
