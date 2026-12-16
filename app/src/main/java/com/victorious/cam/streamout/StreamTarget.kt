package com.victorious.cam.streamout

/** Output protocols VictorCam can push the live feed to. */
enum class StreamProtocol(val label: String) {
    RTMP("RTMP"),
    SRT("SRT"),
    RTSP("RTSP");
}

/** SRT AES key length, as libsrt's pbkeylen option (bytes). */
enum class SrtKeyLength(val bytes: Int) {
    AES128(16),
    AES192(24),
    AES256(32);

    companion object {
        fun fromBytes(bytes: Int): SrtKeyLength? = entries.firstOrNull { it.bytes == bytes }
    }
}

/**
 * A validated stream-out destination.
 *
 * [encoderUrl] is what the encoder connects to (SRT passphrase and key length removed from it,
 * because they are passed separately). [displayUrl] is safe to show on screen and in logs:
 * the RTMP stream key, user-info password and SRT passphrase are masked.
 */
data class StreamTarget(
    val protocol: StreamProtocol,
    val secure: Boolean,
    val host: String,
    val port: Int,
    val encoderUrl: String,
    val displayUrl: String,
    val srtPassphrase: String? = null,
    val srtKeyLength: SrtKeyLength? = null,
    val user: String? = null,
    val password: String? = null
)

sealed class TargetParse {
    data class Ok(val target: StreamTarget) : TargetParse()
    data class Error(val message: String) : TargetParse()
}

/**
 * Parses and checks a stream-out URL before anything touches the network. Pure, so JVM-testable.
 *
 * Accepted:
 * - rtmp://host[:port]/app/streamKey, rtmps://... (default ports 1935 / 443)
 * - srt://host:port[?streamid=...&latency=ms&passphrase=...&pbkeylen=16|24|32] (caller mode only)
 * - rtsp://host[:port]/path, rtsps://... (default ports 554 / 322)
 */
object StreamTargetParser {
    const val SRT_PASSPHRASE_MIN = 10
    const val SRT_PASSPHRASE_MAX = 79
    const val MASK = "****"

    private val SRT_STRIPPED_KEYS = setOf("passphrase", "pbkeylen", "mode")

    fun parse(raw: String): TargetParse {
        val input = raw.trim()
        if (input.isEmpty()) return err("Enter a stream URL, for example rtmp://192.168.1.20/live/victorcam")
        if (input.any { it.isWhitespace() }) return err("The URL must not contain spaces")
        val schemeEnd = input.indexOf("://")
        if (schemeEnd <= 0) return err("The URL needs a scheme: rtmp://, rtmps://, srt://, rtsp:// or rtsps://")
        val scheme = input.substring(0, schemeEnd).lowercase()
        val (protocol, secure) = when (scheme) {
            "rtmp" -> StreamProtocol.RTMP to false
            "rtmps" -> StreamProtocol.RTMP to true
            "srt" -> StreamProtocol.SRT to false
            "rtsp" -> StreamProtocol.RTSP to false
            "rtsps" -> StreamProtocol.RTSP to true
            else -> return err("Unsupported scheme '$scheme'. Use rtmp, rtmps, srt, rtsp or rtsps")
        }
        val rest = input.substring(schemeEnd + 3)
        val queryStart = rest.indexOf('?')
        val beforeQuery = if (queryStart >= 0) rest.substring(0, queryStart) else rest
        val query = if (queryStart >= 0) rest.substring(queryStart + 1) else ""
        val slash = beforeQuery.indexOf('/')
        val authority = if (slash >= 0) beforeQuery.substring(0, slash) else beforeQuery
        val path = if (slash >= 0) beforeQuery.substring(slash) else ""

        val at = authority.lastIndexOf('@')
        val userInfo = if (at >= 0) authority.substring(0, at) else null
        val hostPort = if (at >= 0) authority.substring(at + 1) else authority
        val (host, portText) = splitHostPort(hostPort) ?: return err("Malformed host in the URL")
        if (host.isEmpty()) return err("The URL has no host")
        if (!isPlausibleHost(host)) return err("'$host' is not a valid host name or IP address")

        val port = if (portText == null) {
            defaultPort(protocol, secure) ?: return err("SRT needs a port, for example srt://192.168.1.20:9000")
        } else {
            portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return err("Port must be a number from 1 to 65535")
        }

        var user: String? = null
        var password: String? = null
        if (userInfo != null) {
            val colon = userInfo.indexOf(':')
            user = if (colon >= 0) userInfo.substring(0, colon) else userInfo
            password = if (colon >= 0) userInfo.substring(colon + 1) else null
            if (user.isEmpty()) return err("Empty user name before '@'")
        }

        val params = parseQuery(query)
        val hostOut = if (host.contains(':')) "[$host]" else host
        val portOut = if (portText != null) ":$port" else ""
        val displayAuth = when {
            user == null -> ""
            password == null -> "$user@"
            else -> "$user:$MASK@"
        }

        return when (protocol) {
            StreamProtocol.RTMP -> {
                val segments = path.split('/').filter { it.isNotEmpty() }
                if (segments.size < 2) {
                    return err("RTMP needs an app and a stream key: rtmp://host/app/streamKey")
                }
                val key = segments.last()
                val shownPath = "/" + (segments.dropLast(1) + maskKey(key)).joinToString("/")
                val shownQuery = if (query.isEmpty()) "" else "?$MASK"
                ok(
                    protocol, secure, host, port,
                    encoderUrl = stripUserInfo(input, userInfo),
                    displayUrl = "$scheme://$displayAuth$hostOut$portOut$shownPath$shownQuery",
                    user = user, password = password
                )
            }
            StreamProtocol.RTSP -> {
                if (path.length <= 1) return err("RTSP needs a path: rtsp://host:8554/victorcam")
                ok(
                    protocol, secure, host, port,
                    encoderUrl = stripUserInfo(input, userInfo),
                    displayUrl = "$scheme://$displayAuth$hostOut$portOut$path" + if (query.isEmpty()) "" else "?$query",
                    user = user, password = password
                )
            }
            StreamProtocol.SRT -> {
                if (userInfo != null) return err("SRT URLs do not take user:password@; use passphrase=")
                val mode = params["mode"]?.lowercase()
                if (mode != null && mode != "caller") {
                    return err("VictorCam connects as an SRT caller. Set the PC side (OBS or the helper) to listener and drop mode=$mode")
                }
                val passphrase = params["passphrase"]
                if (passphrase != null && passphrase.length !in SRT_PASSPHRASE_MIN..SRT_PASSPHRASE_MAX) {
                    return err("SRT passphrase must be $SRT_PASSPHRASE_MIN to $SRT_PASSPHRASE_MAX characters")
                }
                val keyLen = params["pbkeylen"]?.let { v ->
                    v.toIntOrNull()?.let { SrtKeyLength.fromBytes(it) }
                        ?: return err("pbkeylen must be 16, 24 or 32")
                }
                params["latency"]?.let { v ->
                    if (v.toIntOrNull()?.takeIf { it in 20..8000 } == null) return err("latency must be 20 to 8000 ms")
                }
                val kept = queryPairs(query).filter { it.first.lowercase() !in SRT_STRIPPED_KEYS }
                val keptQuery = if (kept.isEmpty()) "" else "?" + kept.joinToString("&") { (k, v) -> if (v == null) k else "$k=$v" }
                val shown = queryPairs(query).filter { it.first.lowercase() != "mode" }
                    .joinToString("&") { (k, v) -> if (k.lowercase() == "passphrase") "$k=$MASK" else if (v == null) k else "$k=$v" }
                ok(
                    protocol, secure, host, port,
                    encoderUrl = "srt://$hostOut:$port$path$keptQuery",
                    displayUrl = "srt://$hostOut:$port$path" + if (shown.isEmpty()) "" else "?$shown",
                    srtPassphrase = passphrase,
                    srtKeyLength = if (passphrase != null) (keyLen ?: SrtKeyLength.AES128) else null
                )
            }
        }
    }

    /** Shows the first 4 characters of a stream key and masks the rest. */
    fun maskKey(key: String): String = if (key.length <= 4) MASK else key.take(4) + MASK

    fun defaultPort(protocol: StreamProtocol, secure: Boolean): Int? = when (protocol) {
        StreamProtocol.RTMP -> if (secure) 443 else 1935
        StreamProtocol.RTSP -> if (secure) 322 else 554
        StreamProtocol.SRT -> null
    }

    private fun splitHostPort(hostPort: String): Pair<String, String?>? {
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            val host = hostPort.substring(1, close)
            val after = hostPort.substring(close + 1)
            return when {
                after.isEmpty() -> host to null
                after.startsWith(":") -> host to after.substring(1)
                else -> null
            }
        }
        val colon = hostPort.lastIndexOf(':')
        if (colon >= 0 && hostPort.indexOf(':') != colon) return null // bare IPv6 must be bracketed
        return if (colon >= 0) hostPort.substring(0, colon) to hostPort.substring(colon + 1) else hostPort to null
    }

    private fun isPlausibleHost(host: String): Boolean {
        if (host.contains(':')) return host.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' }
        if (host.length > 253) return false
        return host.split('.').all { label ->
            label.isNotEmpty() && label.length <= 63 && label.all { it.isLetterOrDigit() || it == '-' || it == '_' } &&
                !label.startsWith('-') && !label.endsWith('-')
        }
    }

    private fun queryPairs(query: String): List<Pair<String, String?>> =
        query.split('&').filter { it.isNotEmpty() }.map { part ->
            val eq = part.indexOf('=')
            if (eq >= 0) part.substring(0, eq) to part.substring(eq + 1) else part to null
        }

    private fun parseQuery(query: String): Map<String, String> =
        queryPairs(query).associate { (k, v) -> k.lowercase() to (v ?: "") }

    private fun stripUserInfo(input: String, userInfo: String?): String =
        if (userInfo == null) input else input.replaceFirst("$userInfo@", "")

    private fun ok(
        protocol: StreamProtocol, secure: Boolean, host: String, port: Int,
        encoderUrl: String, displayUrl: String,
        srtPassphrase: String? = null, srtKeyLength: SrtKeyLength? = null,
        user: String? = null, password: String? = null
    ) = TargetParse.Ok(
        StreamTarget(protocol, secure, host, port, encoderUrl, displayUrl, srtPassphrase, srtKeyLength, user, password)
    )

    private fun err(message: String) = TargetParse.Error(message)
}
