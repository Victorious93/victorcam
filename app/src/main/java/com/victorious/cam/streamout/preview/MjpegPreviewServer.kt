package com.victorious.cam.streamout.preview

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tiny local HTTP server that serves the live feed as MJPEG, for VLC, a browser, or an OBS
 * Browser/Media Source on the same network. Plain JVM sockets (no Android types), so it is tested
 * end to end on the JVM. Every request must carry the session token (?k=...), so other devices on
 * the Wi-Fi cannot watch without the link.
 *
 * @param jpegFrame returns the current frame as JPEG bytes, or null when there is no frame yet.
 */
class MjpegPreviewServer(
    private val jpegFrame: () -> ByteArray?,
    val token: String = newToken(),
    private val maxFps: Int = 15,
    private val maxClients: Int = 4,
    private val bindAddress: InetAddress? = null
) {
    private val running = AtomicBoolean(false)
    private val clients = AtomicInteger(0)
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null

    val isRunning: Boolean get() = running.get()
    val clientCount: Int get() = clients.get()

    /** Bound port, or -1 when stopped. */
    val port: Int get() = server?.localPort ?: -1

    /** Starts listening; [port] 0 picks a free port. Returns the bound port. */
    @Throws(IOException::class)
    fun start(port: Int = DEFAULT_PORT): Int {
        if (!running.compareAndSet(false, true)) return this.port
        try {
            val socket = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddress, port))
            }
            server = socket
            val executor = Executors.newCachedThreadPool { r -> Thread(r, "VictorCam-MJPEG").apply { isDaemon = true } }
            pool = executor
            executor.execute { acceptLoop(socket) }
            return socket.localPort
        } catch (e: IOException) {
            running.set(false)
            throw e
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try { server?.close() } catch (_: IOException) { }
        server = null
        pool?.shutdownNow()
        pool = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            val client = try { socket.accept() } catch (_: IOException) { break }
            try {
                pool?.execute { handle(client) } ?: client.close()
            } catch (_: Exception) {
                closeQuietly(client)
            }
        }
    }

    private fun handle(client: Socket) {
        client.use { s ->
            try {
                s.soTimeout = 5_000
                s.tcpNoDelay = true
                val input = BufferedInputStream(s.getInputStream())
                val request = MjpegProtocol.parseRequestLine(readLine(input))
                drainHeaders(input)
                val out = s.getOutputStream()
                if (request == null) return send(out, 400, "Bad Request", "Bad request")
                if (request.method != "GET" && request.method != "HEAD") return send(out, 405, "Method Not Allowed", "GET only")
                val route = MjpegProtocol.route(request.path)
                if (route == MjpegProtocol.Route.NOT_FOUND) return send(out, 404, "Not Found", "Not found")
                if (!MjpegProtocol.tokenMatches(token, request.query[MjpegProtocol.TOKEN_PARAM])) {
                    return send(out, 403, "Forbidden", "Missing or wrong VictorCam preview key")
                }
                when (route) {
                    MjpegProtocol.Route.INDEX -> {
                        val body = MjpegProtocol.indexHtml(token).toByteArray()
                        out.write(MjpegProtocol.simpleResponse(200, "OK", "text/html; charset=utf-8", body.size).toByteArray())
                        if (request.method == "GET") out.write(body)
                        out.flush()
                    }
                    MjpegProtocol.Route.SNAPSHOT -> {
                        val jpeg = jpegFrame()
                        if (jpeg == null) return send(out, 503, "Service Unavailable", "No live frame yet")
                        out.write(MjpegProtocol.simpleResponse(200, "OK", "image/jpeg", jpeg.size).toByteArray())
                        if (request.method == "GET") out.write(jpeg)
                        out.flush()
                    }
                    MjpegProtocol.Route.STREAM -> stream(s, out)
                    MjpegProtocol.Route.NOT_FOUND -> Unit
                }
            } catch (_: SocketException) {
                // client went away
            } catch (_: IOException) {
            }
        }
    }

    private fun stream(socket: Socket, out: OutputStream) {
        if (clients.incrementAndGet() > maxClients) {
            clients.decrementAndGet()
            return send(out, 503, "Service Unavailable", "Too many preview viewers")
        }
        try {
            socket.soTimeout = 0
            out.write(MjpegProtocol.streamHeaders().toByteArray())
            out.flush()
            val intervalMs = 1000L / maxFps.coerceIn(1, 30)
            var last: ByteArray? = null
            while (running.get() && !socket.isClosed) {
                val started = System.currentTimeMillis()
                val jpeg = jpegFrame() ?: last
                if (jpeg != null) {
                    out.write(MjpegProtocol.partHeader(jpeg.size).toByteArray())
                    out.write(jpeg)
                    out.write("\r\n".toByteArray())
                    out.flush()
                    last = jpeg
                }
                val wait = intervalMs - (System.currentTimeMillis() - started)
                if (wait > 0) Thread.sleep(wait)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            clients.decrementAndGet()
        }
    }

    private fun send(out: OutputStream, status: Int, reason: String, text: String) {
        val body = text.toByteArray()
        out.write(MjpegProtocol.simpleResponse(status, reason, "text/plain; charset=utf-8", body.size).toByteArray())
        out.write(body)
        out.flush()
    }

    companion object {
        const val DEFAULT_PORT = 8080
        private const val MAX_LINE = 4096
        private const val MAX_HEADERS = 64

        fun newToken(): String {
            val bytes = ByteArray(12)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        internal fun readLine(input: InputStream): String? {
            val sb = StringBuilder()
            while (sb.length < MAX_LINE) {
                val c = input.read()
                if (c < 0) return if (sb.isEmpty()) null else sb.toString()
                if (c == '\n'.code) return sb.toString().trimEnd('\r')
                sb.append(c.toChar())
            }
            return null
        }

        private fun drainHeaders(input: InputStream) {
            repeat(MAX_HEADERS) {
                val line = readLine(input) ?: return
                if (line.isEmpty()) return
            }
        }

        private fun closeQuietly(s: Socket) {
            try { s.close() } catch (_: IOException) { }
        }
    }
}
