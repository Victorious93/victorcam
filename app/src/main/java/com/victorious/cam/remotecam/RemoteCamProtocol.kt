package com.victorious.cam.remotecam

import com.victorious.cam.camera.CameraLens
import com.victorious.cam.camera.CameraResolution

/** Commands Phone B (Receiver) can send to Phone A (Host) over `POST /control`. */
sealed class RemoteCamCommand {
    /** Switch to [lens], or toggle front/back when [lens] is null. */
    data class SwitchLens(val lens: CameraLens? = null) : RemoteCamCommand()
    /** Set torch to [enabled], or toggle when [enabled] is null. */
    data class ToggleTorch(val enabled: Boolean? = null) : RemoteCamCommand()
    /** Change capture resolution and/or fps on the host phone. */
    data class SetProfile(val resolution: CameraResolution? = null, val fps: Int? = null) : RemoteCamCommand()
    /** Heartbeat / status query. */
    data object Status : RemoteCamCommand()
}

/** Snapshot of Phone A's camera and device state returned by `GET /status` and `POST /control`. */
data class RemoteCamHostStatus(
    val ok: Boolean = true,
    val lens: CameraLens = CameraLens.BACK,
    val torch: Boolean = false,
    val resolution: CameraResolution = CameraResolution.HD_720,
    val fps: Int = 30,
    val batteryPct: Int = -1,
    val clients: Int = 0,
    val hasFlash: Boolean = false,
    val message: String? = null
)

/**
 * Pure HTTP & JSON framing for Phone-to-Phone Remote Camera streaming and control.
 * Zero Android dependencies so it runs directly on the JVM.
 */
object RemoteCamProtocol {
    const val BOUNDARY = "victorcamremote"
    const val TOKEN_HEADER = "X-VictorCam-Token"
    const val TOKEN_QUERY = "k"
    const val MAX_CONTROL_BODY_BYTES = 4096

    enum class Route { STREAM, SNAPSHOT, STATUS, CONTROL, NOT_FOUND }

    data class HttpRequest(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: String = ""
    ) {
        /** Reads the auth token from `X-VictorCam-Token` header (preferred) or `?k=` query param. */
        fun authToken(): String? =
            headers[TOKEN_HEADER.lowercase()]?.takeIf { it.isNotBlank() }
                ?: query[TOKEN_QUERY]?.takeIf { it.isNotBlank() }
    }

    fun route(path: String): Route = when (path) {
        "/stream.mjpg" -> Route.STREAM
        "/snapshot.jpg" -> Route.SNAPSHOT
        "/status" -> Route.STATUS
        "/control" -> Route.CONTROL
        else -> Route.NOT_FOUND
    }

    fun parseRequestLine(line: String?): Triple<String, String, Map<String, String>>? {
        if (line.isNullOrBlank() || line.length > 2048) return null
        val parts = line.trim().split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) return null
        val target = parts[1]
        if (!target.startsWith("/")) return null
        val q = target.indexOf('?')
        val path = if (q >= 0) target.substring(0, q) else target
        val query = if (q >= 0) {
            target.substring(q + 1).split('&').filter { it.isNotEmpty() }.associate { p ->
                val eq = p.indexOf('=')
                if (eq >= 0) p.substring(0, eq) to p.substring(eq + 1) else p to ""
            }
        } else emptyMap()
        return Triple(parts[0].uppercase(), path, query)
    }

    fun encodeCommand(command: RemoteCamCommand): String = when (command) {
        is RemoteCamCommand.SwitchLens -> {
            if (command.lens != null) {
                "{\"action\":\"switch_lens\",\"lens\":\"${command.lens.name}\"}"
            } else {
                "{\"action\":\"switch_lens\"}"
            }
        }
        is RemoteCamCommand.ToggleTorch -> {
            if (command.enabled != null) {
                "{\"action\":\"toggle_torch\",\"enabled\":${command.enabled}}"
            } else {
                "{\"action\":\"toggle_torch\"}"
            }
        }
        is RemoteCamCommand.SetProfile -> {
            val parts = mutableListOf("\"action\":\"set_profile\"")
            command.resolution?.let { parts += "\"resolution\":\"${it.name}\"" }
            command.fps?.let { parts += "\"fps\":$it" }
            "{${parts.joinToString(",")}}"
        }
        RemoteCamCommand.Status -> "{\"action\":\"status\"}"
    }

    fun parseCommand(json: String?): RemoteCamCommand? {
        val fields = parseSimpleJsonObject(json) ?: return null
        return when (fields["action"]?.lowercase()) {
            "switch_lens" -> {
                val lensName = fields["lens"]
                val lens = lensName?.let { n ->
                    CameraLens.entries.firstOrNull { it.name.equals(n, ignoreCase = true) }
                        ?: return null
                }
                RemoteCamCommand.SwitchLens(lens)
            }
            "toggle_torch" -> {
                val enabled = fields["enabled"]?.let { v ->
                    when (v.lowercase()) {
                        "true" -> true
                        "false" -> false
                        else -> return null
                    }
                }
                RemoteCamCommand.ToggleTorch(enabled)
            }
            "set_profile" -> {
                val res = fields["resolution"]?.let { n ->
                    CameraResolution.entries.firstOrNull {
                        it.name.equals(n, ignoreCase = true) || it.label.equals(n, ignoreCase = true)
                    } ?: return null
                }
                val fps = fields["fps"]?.let { it.toIntOrNull() ?: return null }
                if (res == null && fps == null) return null
                RemoteCamCommand.SetProfile(res, fps)
            }
            "status" -> RemoteCamCommand.Status
            else -> null
        }
    }

    fun encodeStatus(status: RemoteCamHostStatus): String {
        val parts = mutableListOf(
            "\"ok\":${status.ok}",
            "\"lens\":\"${status.lens.name}\"",
            "\"torch\":${status.torch}",
            "\"resolution\":\"${status.resolution.name}\"",
            "\"fps\":${status.fps}",
            "\"batteryPct\":${status.batteryPct}",
            "\"clients\":${status.clients}",
            "\"hasFlash\":${status.hasFlash}"
        )
        status.message?.let { parts += "\"message\":\"${escapeJson(it)}\"" }
        return "{${parts.joinToString(",")}}"
    }

    fun parseStatus(json: String?): RemoteCamHostStatus? {
        val fields = parseSimpleJsonObject(json) ?: return null
        val ok = fields["ok"]?.equals("true", ignoreCase = true) ?: return null
        val lens = fields["lens"]?.let { n ->
            CameraLens.entries.firstOrNull { it.name.equals(n, ignoreCase = true) }
        } ?: CameraLens.BACK
        val torch = fields["torch"]?.equals("true", ignoreCase = true) ?: false
        val resolution = fields["resolution"]?.let { n ->
            CameraResolution.entries.firstOrNull { it.name.equals(n, ignoreCase = true) }
        } ?: CameraResolution.HD_720
        val fps = fields["fps"]?.toIntOrNull() ?: 30
        val batteryPct = fields["batteryPct"]?.toIntOrNull() ?: -1
        val clients = fields["clients"]?.toIntOrNull() ?: 0
        val hasFlash = fields["hasFlash"]?.equals("true", ignoreCase = true) ?: false
        val message = fields["message"]
        return RemoteCamHostStatus(
            ok = ok,
            lens = lens,
            torch = torch,
            resolution = resolution,
            fps = fps,
            batteryPct = batteryPct,
            clients = clients,
            hasFlash = hasFlash,
            message = message
        )
    }

    fun errorJson(message: String): String =
        "{\"ok\":false,\"message\":\"${escapeJson(message)}\"}"

    fun streamHeaders(): String =
        "HTTP/1.1 200 OK\r\n" +
            "Content-Type: multipart/x-mixed-replace; boundary=$BOUNDARY\r\n" +
            "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
            "Pragma: no-cache\r\n" +
            "Connection: close\r\n\r\n"

    fun partHeader(jpegLength: Int): String =
        "--$BOUNDARY\r\nContent-Type: image/jpeg\r\nContent-Length: $jpegLength\r\n\r\n"

    fun simpleResponse(status: Int, reason: String, contentType: String, bodyLength: Int): String =
        "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: $bodyLength\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"

    private fun parseSimpleJsonObject(raw: String?): Map<String, String>? {
        val s = raw?.trim().orEmpty()
        if (s.length < 2 || !s.startsWith('{') || !s.endsWith('}')) return null
        val out = LinkedHashMap<String, String>()
        var i = 1
        val n = s.length - 1
        while (i < n) {
            while (i < n && s[i].isWhitespace()) i++
            if (i >= n) break
            if (s[i] != '"') return null
            val (key, afterKey) = readString(s, i) ?: return null
            i = afterKey
            while (i < n && s[i].isWhitespace()) i++
            if (i >= n || s[i] != ':') return null
            i++
            while (i < n && s[i].isWhitespace()) i++
            if (i >= n) return null
            val value: String
            if (s[i] == '"') {
                val (v, afterVal) = readString(s, i) ?: return null
                value = v
                i = afterVal
            } else {
                val start = i
                while (i < n && s[i] != ',' && !s[i].isWhitespace()) i++
                value = s.substring(start, i)
                if (value.isEmpty()) return null
            }
            out[key] = value
            while (i < n && s[i].isWhitespace()) i++
            if (i < n) {
                if (s[i] != ',') return null
                i++
            }
        }
        return out
    }

    private fun readString(s: String, startQuote: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = startQuote + 1
        while (i < s.length) {
            val c = s[i]
            if (c == '"') return sb.toString() to (i + 1)
            if (c == '\\') {
                i++
                if (i >= s.length) return null
                when (val esc = s[i]) {
                    '"', '\\', '/' -> sb.append(esc)
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> return null
                }
            } else {
                sb.append(c)
            }
            i++
        }
        return null
    }

    private fun escapeJson(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }
}
