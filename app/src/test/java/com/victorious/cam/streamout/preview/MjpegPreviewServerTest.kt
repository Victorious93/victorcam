package com.victorious.cam.streamout.preview

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket

/** Real loopback sockets: starts the server on a free port and talks HTTP to it. */
class MjpegPreviewServerTest {
    private val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
    @Volatile private var frame: ByteArray? = fakeJpeg
    private val server = MjpegPreviewServer(
        jpegFrame = { frame }, token = "testtoken", maxFps = 30, maxClients = 1,
        bindAddress = InetAddress.getLoopbackAddress()
    )
    private var port = 0

    @After fun tearDown() = server.stop()

    private fun start() { port = server.start(0) }

    private fun request(path: String, method: String = "GET"): Pair<String, ByteArray> {
        Socket(InetAddress.getLoopbackAddress(), port).use { s ->
            s.soTimeout = 3000
            s.getOutputStream().write("$method $path HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            s.getOutputStream().flush()
            val all = s.getInputStream().readBytes()
            val sep = indexOf(all, "\r\n\r\n".toByteArray())
            return String(all, 0, sep) to all.copyOfRange(sep + 4, all.size)
        }
    }

    @Test fun snapshotNeedsToken() {
        start()
        assertTrue(request("/snapshot.jpg").first.startsWith("HTTP/1.1 403"))
        assertTrue(request("/snapshot.jpg?k=wrongtoken").first.startsWith("HTTP/1.1 403"))
        val (head, body) = request("/snapshot.jpg?k=testtoken")
        assertTrue(head, head.startsWith("HTTP/1.1 200"))
        assertTrue(head.contains("Content-Type: image/jpeg"))
        assertArrayEquals(fakeJpeg, body)
    }

    @Test fun snapshotWithoutFrameIs503() {
        frame = null
        start()
        assertTrue(request("/snapshot.jpg?k=testtoken").first.startsWith("HTTP/1.1 503"))
    }

    @Test fun indexAndErrors() {
        start()
        val (head, body) = request("/?k=testtoken")
        assertTrue(head.startsWith("HTTP/1.1 200"))
        assertTrue(String(body).contains("/stream.mjpg?k=testtoken"))
        assertTrue(request("/nope?k=testtoken").first.startsWith("HTTP/1.1 404"))
        assertTrue(request("/?k=testtoken", method = "POST").first.startsWith("HTTP/1.1 405"))
        val head2 = request("/snapshot.jpg?k=testtoken", method = "HEAD")
        assertTrue(head2.first.startsWith("HTTP/1.1 200"))
        assertEquals(0, head2.second.size)
    }

    @Test fun streamSendsMultipartFramesAndLimitsViewers() {
        start()
        Socket(InetAddress.getLoopbackAddress(), port).use { s ->
            s.soTimeout = 3000
            s.getOutputStream().write("GET /stream.mjpg?k=testtoken HTTP/1.1\r\n\r\n".toByteArray())
            val input = s.getInputStream()
            val head = readUntil(input, "\r\n\r\n")
            assertTrue(head, head.contains("multipart/x-mixed-replace; boundary=victorcamframe"))
            repeat(3) {
                val part = readUntil(input, "\r\n\r\n")
                assertTrue(part, part.contains("--victorcamframe"))
                assertTrue(part.contains("Content-Length: " + fakeJpeg.size))
                val body = ByteArray(fakeJpeg.size)
                var read = 0
                while (read < body.size) read += input.read(body, read, body.size - read)
                assertArrayEquals(fakeJpeg, body)
            }
            // maxClients = 1: a second viewer is turned away while the first watches
            waitFor { server.clientCount == 1 }
            assertTrue(request("/stream.mjpg?k=testtoken").first.startsWith("HTTP/1.1 503"))
        }
    }

    @Test fun stopClosesPort() {
        start()
        assertTrue(server.isRunning)
        server.stop()
        assertEquals(-1, server.port)
        val refused = runCatching { Socket(InetAddress.getLoopbackAddress(), port).close() }.isFailure
        assertTrue(refused)
    }

    @Test fun tokensAreRandomHex() {
        val a = MjpegPreviewServer.newToken()
        val b = MjpegPreviewServer.newToken()
        assertEquals(24, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
        assertTrue(a != b)
    }

    private fun waitFor(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 2000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(10)
    }

    private fun readUntil(input: InputStream, marker: String): String {
        val out = ByteArrayOutputStream()
        val m = marker.toByteArray()
        while (true) {
            val c = input.read()
            if (c < 0) break
            out.write(c)
            val b = out.toByteArray()
            if (b.size >= m.size && b.copyOfRange(b.size - m.size, b.size).contentEquals(m)) break
        }
        return String(out.toByteArray())
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
