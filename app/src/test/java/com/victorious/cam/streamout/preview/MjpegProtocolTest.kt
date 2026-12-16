package com.victorious.cam.streamout.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MjpegProtocolTest {
    @Test fun parsesRequestLine() {
        val r = MjpegProtocol.parseRequestLine("GET /stream.mjpg?k=abc&x=1 HTTP/1.1")!!
        assertEquals("GET", r.method)
        assertEquals("/stream.mjpg", r.path)
        assertEquals("abc", r.query["k"])
        assertEquals("1", r.query["x"])
    }

    @Test fun rejectsMalformedLines() {
        assertNull(MjpegProtocol.parseRequestLine(null))
        assertNull(MjpegProtocol.parseRequestLine(""))
        assertNull(MjpegProtocol.parseRequestLine("GET /"))
        assertNull(MjpegProtocol.parseRequestLine("GET stream HTTP/1.1"))
        assertNull(MjpegProtocol.parseRequestLine("GET / SPDY/3"))
        assertNull(MjpegProtocol.parseRequestLine("GET /" + "a".repeat(3000) + " HTTP/1.1"))
    }

    @Test fun routes() {
        assertEquals(MjpegProtocol.Route.INDEX, MjpegProtocol.route("/"))
        assertEquals(MjpegProtocol.Route.STREAM, MjpegProtocol.route("/stream.mjpg"))
        assertEquals(MjpegProtocol.Route.SNAPSHOT, MjpegProtocol.route("/snapshot.jpg"))
        assertEquals(MjpegProtocol.Route.NOT_FOUND, MjpegProtocol.route("/../etc/passwd"))
    }

    @Test fun tokenCheck() {
        assertTrue(MjpegProtocol.tokenMatches("abc123", "abc123"))
        assertFalse(MjpegProtocol.tokenMatches("abc123", "abc124"))
        assertFalse(MjpegProtocol.tokenMatches("abc123", "abc"))
        assertFalse(MjpegProtocol.tokenMatches("abc123", null))
    }

    @Test fun framing() {
        assertTrue(MjpegProtocol.streamHeaders().contains("multipart/x-mixed-replace; boundary=victorcamframe"))
        assertEquals("--victorcamframe\r\nContent-Type: image/jpeg\r\nContent-Length: 42\r\n\r\n", MjpegProtocol.partHeader(42))
        assertTrue(MjpegProtocol.simpleResponse(404, "Not Found", "text/plain", 3).startsWith("HTTP/1.1 404 Not Found\r\n"))
    }

    @Test fun urlsCarryToken() {
        val u = MjpegProtocol.urls("192.168.1.9", 8080, "tok")
        assertEquals("http://192.168.1.9:8080/?k=tok", u.page)
        assertEquals("http://192.168.1.9:8080/stream.mjpg?k=tok", u.mjpeg)
        assertEquals("http://192.168.1.9:8080/snapshot.jpg?k=tok", u.snapshot)
        assertEquals("http://[fe80::1]:8080/?k=tok", MjpegProtocol.urls("fe80::1", 8080, "tok").page)
    }

    @Test fun indexPageEmbedsStream() {
        assertTrue(MjpegProtocol.indexHtml("tok").contains("/stream.mjpg?k=tok"))
    }
}
