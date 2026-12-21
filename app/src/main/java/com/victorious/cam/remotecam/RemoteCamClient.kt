package com.victorious.cam.remotecam

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/** Connection lifecycle for Phone B (Receiver). */
enum class RemoteCamConnectionState(val label: String) {
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting…"),
    CONNECTED("Connected"),
    RECONNECTING("Reconnecting…"),
    FAILED("Failed")
}

/** Pure exponential backoff calculator for receiver reconnects. JVM-testable. */
class RemoteCamReconnectPolicy(
    val initialDelayMs: Long = 1_000L,
    val maxDelayMs: Long = 8_000L,
    val maxAttempts: Int = 8
) {
    fun delayForAttempt(attempt: Int): Long? {
        if (attempt < 1 || attempt > maxAttempts) return null
        val shift = (attempt - 1).coerceAtMost(10)
        val raw = initialDelayMs * (1L shl shift)
        return raw.coerceAtMost(maxDelayMs)
    }
}

/**
 * Pure JVM HTTP client for Phone B (Receiver) connecting to Phone A's [RemoteCamHostServer]:
 * - Streams MJPEG frames from `/stream.mjpg` with `X-VictorCam-Token` auth header
 * - Sends camera control commands via `POST /control`
 * - Polls telemetry via `GET /status`
 */
class RemoteCamClient(
    private val payload: RemoteCamPairingPayload,
    private val reconnectPolicy: RemoteCamReconnectPolicy = RemoteCamReconnectPolicy(),
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 6_000
) {
    private val cancelled = AtomicBoolean(false)
    @Volatile private var activeConn: HttpURLConnection? = null

    fun cancel() {
        cancelled.set(true)
        try { activeConn?.disconnect() } catch (_: Exception) { }
    }

    /**
     * Blocking MJPEG receive loop with automatic reconnect. Runs until [cancel] is called,
     * an auth rejection (403) occurs, or [reconnectPolicy] exhausts attempts.
     */
    fun streamLoop(
        onState: (RemoteCamConnectionState, String?) -> Unit,
        onFrame: (ByteArray) -> Unit,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) }
    ) {
        val baseUrl = payload.directBaseUrl()
        if (baseUrl == null) {
            onState(RemoteCamConnectionState.FAILED, "Missing direct host address")
            return
        }
        cancelled.set(false)
        var attempts = 0
        onState(RemoteCamConnectionState.CONNECTING, null)

        while (!cancelled.get()) {
            try {
                val url = URL("$baseUrl/stream.mjpg")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty(RemoteCamProtocol.TOKEN_HEADER, payload.token)
                    useCaches = false
                }
                activeConn = conn
                val code = conn.responseCode
                if (code == 403) {
                    onState(RemoteCamConnectionState.FAILED, "Host rejected session token (403)")
                    conn.disconnect()
                    return
                }
                if (code != 200) {
                    conn.disconnect()
                    throw IOException("Host returned HTTP $code")
                }

                attempts = 0
                onState(RemoteCamConnectionState.CONNECTED, null)
                BufferedInputStream(conn.inputStream, 32 * 1024).use { stream ->
                    readMultipartFrames(stream, onFrame)
                }
                conn.disconnect()
            } catch (e: Exception) {
                if (cancelled.get()) break
                attempts++
                val delay = reconnectPolicy.delayForAttempt(attempts)
                if (delay == null) {
                    onState(
                        RemoteCamConnectionState.FAILED,
                        "Lost connection to host: ${e.message ?: e.javaClass.simpleName}"
                    )
                    return
                }
                onState(
                    RemoteCamConnectionState.RECONNECTING,
                    "Retry $attempts/${reconnectPolicy.maxAttempts} in ${delay / 1000}s…"
                )
                try {
                    sleepFn(delay)
                } catch (_: InterruptedException) {
                    break
                }
            } finally {
                activeConn = null
            }
        }
        onState(RemoteCamConnectionState.DISCONNECTED, null)
    }

    /** Sends a remote control command to Phone A (`POST /control`). */
    fun sendCommand(command: RemoteCamCommand): Result<RemoteCamHostStatus> {
        val baseUrl = payload.directBaseUrl()
            ?: return Result.failure(IllegalStateException("Remote control is only available in Direct mode"))
        return runCatching {
            val conn = (URL("$baseUrl/control").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty(RemoteCamProtocol.TOKEN_HEADER, payload.token)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                val body = RemoteCamProtocol.encodeCommand(command).toByteArray(StandardCharsets.UTF_8)
                conn.outputStream.use { it.write(body) }
                val code = conn.responseCode
                val text = readResponseBody(conn)
                if (code == 403) error("Host rejected session token")
                val status = RemoteCamProtocol.parseStatus(text)
                    ?: error("Unexpected response from host (HTTP $code)")
                if (code !in 200..299 || !status.ok) {
                    error(status.message ?: "Host rejected command (HTTP $code)")
                }
                status
            } finally {
                conn.disconnect()
            }
        }
    }

    /** Fetches current telemetry from Phone A (`GET /status`). */
    fun fetchStatus(): Result<RemoteCamHostStatus> {
        val baseUrl = payload.directBaseUrl()
            ?: return Result.failure(IllegalStateException("Status endpoint is only available in Direct mode"))
        return runCatching {
            val conn = (URL("$baseUrl/status").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty(RemoteCamProtocol.TOKEN_HEADER, payload.token)
            }
            try {
                val code = conn.responseCode
                val text = readResponseBody(conn)
                if (code == 403) error("Host rejected session token")
                if (code != 200) error("Host returned HTTP $code")
                RemoteCamProtocol.parseStatus(text) ?: error("Malformed host status")
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun readMultipartFrames(stream: InputStream, onFrame: (ByteArray) -> Unit) {
        while (!cancelled.get()) {
            // Find boundary line starting with "--"
            var line = readAsciiLine(stream) ?: return
            while (!line.startsWith("--")) {
                line = readAsciiLine(stream) ?: return
            }
            // Read part headers until blank line
            var contentLength = -1
            while (true) {
                val header = readAsciiLine(stream) ?: return
                if (header.isEmpty()) break
                val colon = header.indexOf(':')
                if (colon > 0) {
                    val name = header.substring(0, colon).trim()
                    if (name.equals("Content-Length", ignoreCase = true)) {
                        contentLength = header.substring(colon + 1).trim().toIntOrNull() ?: -1
                    }
                }
            }
            if (contentLength <= 0 || contentLength > MAX_FRAME_BYTES) {
                throw IOException("Invalid MJPEG part length: $contentLength")
            }
            val jpeg = readExactBytes(stream, contentLength) ?: return
            onFrame(jpeg)
        }
    }

    private fun readAsciiLine(stream: InputStream): String? {
        val sb = StringBuilder(64)
        while (sb.length < 1024) {
            val b = stream.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun readExactBytes(stream: InputStream, length: Int): ByteArray? {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = stream.read(out, offset, length - offset)
            if (n < 0) return null
            offset += n
        }
        return out
    }

    private fun readResponseBody(conn: HttpURLConnection): String {
        val stream = try { conn.inputStream } catch (_: IOException) { conn.errorStream } ?: return ""
        return stream.use { s ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
            out.toString(StandardCharsets.UTF_8.name())
        }
    }

    companion object {
        private const val MAX_FRAME_BYTES = 8 * 1024 * 1024
    }
}
