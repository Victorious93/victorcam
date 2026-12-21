package com.victorious.cam.remotecam

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Authenticated HTTP server on Phone A (Host) for Phone-to-Phone Remote Camera:
 * - `GET /stream.mjpg` — multipart MJPEG feed of Phone A's camera
 * - `GET /snapshot.jpg` — single JPEG frame
 * - `GET /status` — JSON telemetry (lens, torch, resolution, fps, battery, peer count)
 * - `POST /control` — JSON camera control (`switch_lens`, `toggle_torch`, `set_profile`, `status`)
 *
 * Every endpoint requires the per-session token via `X-VictorCam-Token` header or `?k=` query,
 * checked in constant time. Plain JVM sockets (no Android dependencies), so end-to-end JVM-testable.
 */
class RemoteCamHostServer(
    private val jpegFrame: () -> ByteArray?,
    private val statusProvider: () -> RemoteCamHostStatus,
    private val commandHandler: (RemoteCamCommand) -> RemoteCamHostStatus,
    val token: String = RemoteCamPairing.generateSessionToken(),
    private val maxFps: Int = 20,
    private val maxClients: Int = 2,
    private val bindAddress: InetAddress = InetAddress.getByName("0.0.0.0"),
    private val onClientCountChanged: ((Int) -> Unit)? = null
) {
    private val running = AtomicBoolean(false)
    private val clients = AtomicInteger(0)
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null

    val isRunning: Boolean get() = running.get()
    val clientCount: Int get() = clients.get()
    val port: Int get() = server?.localPort ?: -1

    @Throws(IOException::class)
    fun start(port: Int = RemoteCamPairingPayload.DEFAULT_PORT): Int {
        if (!running.compareAndSet(false, true)) return this.port
        try {
            val socket = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddress, port))
            }
            server = socket
            val executor = Executors.newCachedThreadPool { r ->
                Thread(r, "VictorCam-RemoteHost").apply { isDaemon = true }
            }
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
                try { client.close() } catch (_: IOException) { }
            }
        }
    }

    private fun handle(client: Socket) {
        client.use { s ->
            try {
                s.soTimeout = 5_000
                s.tcpNoDelay = true
                val input = BufferedInputStream(s.getInputStream())
                val out = s.getOutputStream()

                val requestLine = readLine(input)
                val parsed = RemoteCamProtocol.parseRequestLine(requestLine)
                    ?: return sendJson(out, 400, "Bad Request", RemoteCamProtocol.errorJson("Bad request"))

                val headers = readHeaders(input)
                val (method, path, query) = parsed
                val route = RemoteCamProtocol.route(path)
                if (route == RemoteCamProtocol.Route.NOT_FOUND) {
                    return sendJson(out, 404, "Not Found", RemoteCamProtocol.errorJson("Not found"))
                }

                val reqHeaderToken = headers[RemoteCamProtocol.TOKEN_HEADER.lowercase()]
                val reqToken = reqHeaderToken?.takeIf { it.isNotBlank() } ?: query[RemoteCamProtocol.TOKEN_QUERY]
                if (!RemoteCamPairing.constantTimeEquals(token, reqToken)) {
                    return sendJson(
                        out,
                        403,
                        "Forbidden",
                        RemoteCamProtocol.errorJson("Missing or invalid VictorCam session token")
                    )
                }

                when (route) {
                    RemoteCamProtocol.Route.STATUS -> {
                        if (method != "GET" && method != "HEAD") {
                            return sendJson(out, 405, "Method Not Allowed", RemoteCamProtocol.errorJson("GET required"))
                        }
                        val st = statusProvider().copy(clients = clients.get())
                        sendJson(out, 200, "OK", RemoteCamProtocol.encodeStatus(st), headOnly = method == "HEAD")
                    }
                    RemoteCamProtocol.Route.CONTROL -> {
                        if (method != "POST") {
                            return sendJson(out, 405, "Method Not Allowed", RemoteCamProtocol.errorJson("POST required"))
                        }
                        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                        if (contentLength < 0 || contentLength > RemoteCamProtocol.MAX_CONTROL_BODY_BYTES) {
                            return sendJson(out, 413, "Payload Too Large", RemoteCamProtocol.errorJson("Control body too large"))
                        }
                        val bodyBytes = readExact(input, contentLength)
                            ?: return sendJson(out, 400, "Bad Request", RemoteCamProtocol.errorJson("Incomplete body"))
                        val cmd = RemoteCamProtocol.parseCommand(String(bodyBytes, StandardCharsets.UTF_8))
                            ?: return sendJson(out, 400, "Bad Request", RemoteCamProtocol.errorJson("Invalid control command"))
                        val result = commandHandler(cmd).copy(clients = clients.get())
                        val code = if (result.ok) 200 else 400
                        val reason = if (result.ok) "OK" else "Bad Request"
                        sendJson(out, code, reason, RemoteCamProtocol.encodeStatus(result))
                    }
                    RemoteCamProtocol.Route.SNAPSHOT -> {
                        if (method != "GET" && method != "HEAD") {
                            return sendJson(out, 405, "Method Not Allowed", RemoteCamProtocol.errorJson("GET required"))
                        }
                        val frame = jpegFrame()
                            ?: return sendJson(out, 503, "Service Unavailable", RemoteCamProtocol.errorJson("No camera frame yet"))
                        out.write(RemoteCamProtocol.simpleResponse(200, "OK", "image/jpeg", frame.size).toByteArray(StandardCharsets.US_ASCII))
                        if (method != "HEAD") out.write(frame)
                        out.flush()
                    }
                    RemoteCamProtocol.Route.STREAM -> {
                        if (method != "GET" && method != "HEAD") {
                            return sendJson(out, 405, "Method Not Allowed", RemoteCamProtocol.errorJson("GET required"))
                        }
                        if (method == "HEAD") {
                            out.write(RemoteCamProtocol.streamHeaders().toByteArray(StandardCharsets.US_ASCII))
                            out.flush()
                            return
                        }
                        streamFrames(s, out)
                    }
                    RemoteCamProtocol.Route.NOT_FOUND -> Unit
                }
            } catch (_: SocketException) {
                // Client disconnected
            } catch (_: IOException) {
                // Peer dropped or timed out
            }
        }
    }

    private fun streamFrames(socket: Socket, out: OutputStream) {
        val current = clients.incrementAndGet()
        if (current > maxClients) {
            clients.decrementAndGet()
            sendJson(out, 503, "Service Unavailable", RemoteCamProtocol.errorJson("Host viewer limit reached"))
            return
        }
        onClientCountChanged?.invoke(current)
        try {
            socket.soTimeout = 0
            out.write(RemoteCamProtocol.streamHeaders().toByteArray(StandardCharsets.US_ASCII))
            out.flush()
            val intervalMs = (1000L / maxFps.coerceAtLeast(1)).coerceAtLeast(25L)
            while (running.get() && !Thread.currentThread().isInterrupted) {
                val frame = jpegFrame()
                if (frame != null) {
                    out.write(RemoteCamProtocol.partHeader(frame.size).toByteArray(StandardCharsets.US_ASCII))
                    out.write(frame)
                    out.write(CRLF)
                    out.flush()
                }
                try {
                    Thread.sleep(intervalMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
        } finally {
            val remaining = clients.decrementAndGet()
            onClientCountChanged?.invoke(remaining)
        }
    }

    private fun sendJson(
        out: OutputStream,
        status: Int,
        reason: String,
        json: String,
        headOnly: Boolean = false
    ) {
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        out.write(
            RemoteCamProtocol.simpleResponse(status, reason, "application/json; charset=utf-8", bytes.size)
                .toByteArray(StandardCharsets.US_ASCII)
        )
        if (!headOnly) out.write(bytes)
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val buf = StringBuilder(128)
        while (buf.length < 2048) {
            val b = input.read()
            if (b < 0) return if (buf.isEmpty()) null else buf.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.append(b.toChar())
        }
        return buf.toString()
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        var count = 0
        while (count < 64) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val name = line.substring(0, colon).trim().lowercase()
                val value = line.substring(colon + 1).trim()
                map[name] = value
            }
            count++
        }
        return map
    }

    private fun readExact(input: InputStream, length: Int): ByteArray? {
        if (length == 0) return ByteArray(0)
        val out = ByteArrayOutputStream(length)
        val buf = ByteArray(minOf(length, 1024))
        var remaining = length
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size, remaining))
            if (n < 0) return null
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    companion object {
        private val CRLF = "\r\n".toByteArray(StandardCharsets.US_ASCII)
    }
}
