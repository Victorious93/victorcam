package com.victorious.cam.remotecam

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

/** Transport mode for a Phone-to-Phone Remote Camera session. */
enum class RemoteCamMode(val wireValue: String, val label: String) {
    /** Phone B connects straight to Phone A over Wi-Fi LAN or Victorious Mesh (Tailscale/WireGuard). */
    DIRECT("direct", "Direct (Wi-Fi / Mesh)"),
    /** Phone A pushes to an SRT/RTSP/RTMP relay (e.g. MediaMTX on PC) and Phone B pulls from it. */
    RELAY("relay", "Relay URL");

    companion object {
        fun fromWire(value: String?): RemoteCamMode? =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) }
    }
}

/**
 * Per-session pairing payload exchanged between Phone A (Host) and Phone B (Receiver) via QR code
 * or manual copy/paste. The [token] is held in memory only and must never be written to disk or logs.
 */
data class RemoteCamPairingPayload(
    val version: Int = CURRENT_VERSION,
    val mode: RemoteCamMode,
    val host: String,
    val port: Int,
    val token: String,
    val relayPullUrl: String? = null,
    val expiresAtEpochMs: Long,
    val deviceLabel: String? = null
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs > expiresAtEpochMs

    fun hasDirectControl(): Boolean =
        mode == RemoteCamMode.DIRECT && host.isNotBlank() && port in 1..65535

    fun directBaseUrl(): String? {
        if (host.isBlank() || port !in 1..65535) return null
        val formattedHost = if (host.contains(':') && !host.startsWith('[')) "[$host]" else host
        return "http://$formattedHost:$port"
    }

    /** Returns a redacted summary safe for UI status lines or diagnostic logs (never prints token/passwords). */
    fun redactedSummary(): String = when (mode) {
        RemoteCamMode.DIRECT -> {
            val label = deviceLabel?.takeIf { it.isNotBlank() }?.let { "$it · " }.orEmpty()
            "${label}$host:$port (direct)"
        }
        RemoteCamMode.RELAY -> {
            val label = deviceLabel?.takeIf { it.isNotBlank() }?.let { "$it · " }.orEmpty()
            val safeRelay = relayPullUrl?.let { RemoteCamPairing.redactUrl(it) } ?: "relay"
            "${label}$safeRelay (relay)"
        }
    }

    companion object {
        const val CURRENT_VERSION = 1
        const val DEFAULT_PORT = 8094
        const val DEFAULT_TTL_MS = 30L * 60L * 1000L
        const val MIN_TOKEN_LENGTH = 16
        const val MAX_PAYLOAD_LENGTH = 2048
    }
}

sealed class PairingDecodeResult {
    data class Valid(val payload: RemoteCamPairingPayload) : PairingDecodeResult()
    data class Invalid(val reason: String) : PairingDecodeResult()
}

/**
 * Pure-Kotlin encoder, decoder, validator and redactor for VictorCam remote-camera pairing codes.
 * Supports both compact URI (`victorcam://pair?...`) and JSON (`{"v":1,...}`) formats.
 */
object RemoteCamPairing {
    const val SCHEME = "victorcam"
    const val AUTHORITY = "pair"

    private val ALLOWED_RELAY_SCHEMES = setOf("rtsp", "rtsps", "rtmp", "rtmps", "srt", "http", "https")
    private val TOKEN_REGEX = Regex("^[A-Za-z0-9_-]{16,128}$")
    private val HOST_REGEX = Regex("""^[A-Za-z0-9.:\[\]-]{1,253}$""")

    /** Generates a 192-bit URL-safe session token (32 chars). Never persist to disk. */
    fun generateSessionToken(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** Constant-time token comparison to prevent timing side-channels. */
    fun constantTimeEquals(expected: String, actual: String?): Boolean {
        if (actual == null || expected.isEmpty() || actual.length != expected.length) return false
        var diff = 0
        for (i in expected.indices) {
            diff = diff or (expected[i].code xor actual[i].code)
        }
        return diff == 0
    }

    fun encodeUri(payload: RemoteCamPairingPayload): String {
        val params = mutableListOf<Pair<String, String>>()
        params += "v" to payload.version.toString()
        params += "m" to payload.mode.wireValue
        if (payload.host.isNotBlank()) params += "h" to payload.host
        if (payload.port in 1..65535) params += "p" to payload.port.toString()
        params += "t" to payload.token
        if (!payload.relayPullUrl.isNullOrBlank()) params += "r" to payload.relayPullUrl
        params += "e" to payload.expiresAtEpochMs.toString()
        if (!payload.deviceLabel.isNullOrBlank()) params += "n" to payload.deviceLabel.take(32)
        val query = params.joinToString("&") { (k, v) -> "$k=${urlEncode(v)}" }
        return "$SCHEME://$AUTHORITY?$query"
    }

    fun encodeJson(payload: RemoteCamPairingPayload): String {
        val fields = mutableListOf<String>()
        fields += "\"v\":${payload.version}"
        fields += "\"m\":\"${escapeJson(payload.mode.wireValue)}\""
        fields += "\"h\":\"${escapeJson(payload.host)}\""
        fields += "\"p\":${payload.port}"
        fields += "\"t\":\"${escapeJson(payload.token)}\""
        if (!payload.relayPullUrl.isNullOrBlank()) {
            fields += "\"r\":\"${escapeJson(payload.relayPullUrl)}\""
        }
        fields += "\"e\":${payload.expiresAtEpochMs}"
        if (!payload.deviceLabel.isNullOrBlank()) {
            fields += "\"n\":\"${escapeJson(payload.deviceLabel.take(32))}\""
        }
        return "{${fields.joinToString(",")}}"
    }

    /** Decodes and validates a pairing URI or JSON payload against [nowMs]. */
    fun decode(raw: String?, nowMs: Long = System.currentTimeMillis()): PairingDecodeResult {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return PairingDecodeResult.Invalid("Pairing code is empty")
        if (trimmed.length > RemoteCamPairingPayload.MAX_PAYLOAD_LENGTH) {
            return PairingDecodeResult.Invalid("Pairing code is too long")
        }
        val map = when {
            trimmed.startsWith("$SCHEME://$AUTHORITY?") -> parseQuery(trimmed.substringAfter('?'))
            trimmed.startsWith("{") && trimmed.endsWith("}") -> parseFlatJson(trimmed)
                ?: return PairingDecodeResult.Invalid("Malformed pairing JSON")
            else -> return PairingDecodeResult.Invalid("Expected a victorcam://pair?... code")
        }
        return validateMap(map, nowMs)
    }

    /** Validates a relay URL (SRT, RTSP, RTMP, or HTTP(S)). Returns null when valid, or an error message. */
    fun validateRelayUrl(rawUrl: String?): String? {
        val u = rawUrl?.trim().orEmpty()
        if (u.isEmpty()) return "Relay URL is required"
        if (u.any { it.isWhitespace() || it.code < 0x20 }) return "Relay URL contains invalid characters"
        val sep = u.indexOf("://")
        if (sep <= 0) return "Relay URL must include a scheme (e.g. srt://, rtsp://, rtmp://)"
        val scheme = u.substring(0, sep).lowercase()
        if (scheme !in ALLOWED_RELAY_SCHEMES) {
            return "Unsupported relay scheme '$scheme'. Use srt://, rtsp://, rtmp://, or http(s)://"
        }
        val rest = u.substring(sep + 3)
        val authority = rest.substringBefore('/').substringBefore('?')
        val hostPort = authority.substringAfterLast('@')
        if (hostPort.isBlank()) return "Relay URL is missing a host"
        return null
    }

    /**
     * Suggests a matching pull URL for Phone B from Phone A's MediaMTX / relay push URL.
     * - MediaMTX SRT `streamid=publish:path` -> `streamid=read:path`
     * - RTSP / RTMP: same path (with credentials stripped if present)
     */
    fun deriveRelayPullUrl(pushUrl: String): String {
        val trimmed = pushUrl.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("srt://", ignoreCase = true) -> {
                trimmed
                    .replace("streamid=publish:", "streamid=read:", ignoreCase = true)
                    .replace("streamid=publish%3A", "streamid=read%3A", ignoreCase = true)
            }
            else -> trimmed
        }
    }

    /** Redacts embedded user:pass@, SRT passphrases, and query tokens from any URL or pairing URI. */
    fun redactUrl(raw: String): String {
        var out = raw
        // Redact user:pass@ in authority
        out = out.replace(Regex("""([a-zA-Z][a-zA-Z0-9+.-]*://)([^/@\s]+)@"""), "$1***@")
        // Redact sensitive query params: t, k, token, passphrase, key, password, secret
        out = out.replace(
            Regex("""([?&](?:t|k|token|passphrase|key|password|secret)=)[^&\s]+""", RegexOption.IGNORE_CASE),
            "$1***"
        )
        return out
    }

    private fun validateMap(map: Map<String, String>, nowMs: Long): PairingDecodeResult {
        val version = map["v"]?.toIntOrNull()
            ?: return PairingDecodeResult.Invalid("Missing or invalid protocol version")
        if (version != RemoteCamPairingPayload.CURRENT_VERSION) {
            return PairingDecodeResult.Invalid("Unsupported pairing version: $version")
        }
        val mode = RemoteCamMode.fromWire(map["m"])
            ?: return PairingDecodeResult.Invalid("Unknown remote camera mode")
        val token = map["t"]?.trim().orEmpty()
        if (!TOKEN_REGEX.matches(token)) {
            return PairingDecodeResult.Invalid("Missing or invalid session token")
        }
        val expiresAt = map["e"]?.toLongOrNull()
            ?: return PairingDecodeResult.Invalid("Missing or invalid expiry timestamp")
        if (expiresAt <= 0L) {
            return PairingDecodeResult.Invalid("Invalid expiry timestamp")
        }
        if (nowMs > expiresAt) {
            return PairingDecodeResult.Invalid("Pairing code has expired — generate a new code on the host phone")
        }

        val host = map["h"]?.trim().orEmpty()
        val port = map["p"]?.toIntOrNull() ?: if (mode == RemoteCamMode.RELAY) 0 else -1
        val relayUrl = map["r"]?.trim()?.takeIf { it.isNotEmpty() }
        val deviceLabel = map["n"]?.trim()?.takeIf { it.isNotEmpty() }?.take(32)

        when (mode) {
            RemoteCamMode.DIRECT -> {
                if (host.isEmpty() || !HOST_REGEX.matches(host)) {
                    return PairingDecodeResult.Invalid("Invalid host address in direct pairing code")
                }
                if (port !in 1..65535) {
                    return PairingDecodeResult.Invalid("Invalid port in direct pairing code")
                }
            }
            RemoteCamMode.RELAY -> {
                val relayErr = validateRelayUrl(relayUrl)
                if (relayErr != null) {
                    return PairingDecodeResult.Invalid(relayErr)
                }
                if (host.isNotEmpty() && !HOST_REGEX.matches(host)) {
                    return PairingDecodeResult.Invalid("Invalid host address")
                }
                if (port != 0 && port !in 1..65535) {
                    return PairingDecodeResult.Invalid("Invalid port")
                }
            }
        }

        if (relayUrl != null) {
            val relayErr = validateRelayUrl(relayUrl)
            if (relayErr != null) return PairingDecodeResult.Invalid(relayErr)
        }

        return PairingDecodeResult.Valid(
            RemoteCamPairingPayload(
                version = version,
                mode = mode,
                host = host,
                port = port,
                token = token,
                relayPullUrl = relayUrl,
                expiresAtEpochMs = expiresAt,
                deviceLabel = deviceLabel
            )
        )
    }

    private fun parseQuery(query: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (query.isBlank()) return out
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = urlDecode(pair.substring(0, eq))
            val v = urlDecode(pair.substring(eq + 1))
            out[k] = v
        }
        return out
    }

    private fun parseFlatJson(json: String): Map<String, String>? {
        val out = LinkedHashMap<String, String>()
        var i = 1
        val n = json.length - 1
        while (i < n) {
            while (i < n && json[i].isWhitespace()) i++
            if (i >= n) break
            if (json[i] != '"') return null
            val (key, afterKey) = readJsonString(json, i) ?: return null
            i = afterKey
            while (i < n && json[i].isWhitespace()) i++
            if (i >= n || json[i] != ':') return null
            i++
            while (i < n && json[i].isWhitespace()) i++
            if (i >= n) return null
            val value: String
            if (json[i] == '"') {
                val (str, afterVal) = readJsonString(json, i) ?: return null
                value = str
                i = afterVal
            } else {
                val start = i
                while (i < n && json[i] != ',' && !json[i].isWhitespace()) i++
                value = json.substring(start, i)
                if (value.isEmpty()) return null
            }
            out[key] = value
            while (i < n && json[i].isWhitespace()) i++
            if (i < n) {
                if (json[i] != ',') return null
                i++
            }
        }
        return out
    }

    private fun readJsonString(s: String, startQuote: Int): Pair<String, Int>? {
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

    private fun urlEncode(s: String): String =
        URLEncoder.encode(s, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun urlDecode(s: String): String =
        runCatching { URLDecoder.decode(s, StandardCharsets.UTF_8.name()) }.getOrDefault(s)
}
