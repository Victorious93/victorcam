package com.victorious.cam.streamout.preview

/** HTTP and multipart framing for the local MJPEG preview. Pure, so JVM-testable. */
object MjpegProtocol {
    const val BOUNDARY = "victorcamframe"
    const val TOKEN_PARAM = "k"

    enum class Route { INDEX, STREAM, SNAPSHOT, NOT_FOUND }

    data class Request(val method: String, val path: String, val query: Map<String, String>)

    /** Parses "GET /stream.mjpg?k=abc HTTP/1.1". Returns null for anything malformed. */
    fun parseRequestLine(line: String?): Request? {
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
        return Request(parts[0].uppercase(), path, query)
    }

    fun route(path: String): Route = when (path) {
        "/", "/index.html" -> Route.INDEX
        "/stream.mjpg" -> Route.STREAM
        "/snapshot.jpg" -> Route.SNAPSHOT
        else -> Route.NOT_FOUND
    }

    /** Constant-time token comparison. */
    fun tokenMatches(expected: String, given: String?): Boolean {
        if (given == null || given.length != expected.length) return false
        var diff = 0
        for (i in expected.indices) diff = diff or (expected[i].code xor given[i].code)
        return diff == 0
    }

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

    fun indexHtml(token: String): String = """<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>VictorCam preview</title>
<style>body{margin:0;background:#0B0F1A;color:#E6F7FF;font-family:sans-serif;text-align:center}
img{max-width:100%;height:auto;border:2px solid #00E5FF;border-radius:8px;margin-top:12px}
p{color:#FF2BD6;font-size:13px}</style></head>
<body><img src="/stream.mjpg?$TOKEN_PARAM=$token" alt="VictorCam live feed">
<p>VictorCam local preview &middot; user-owned content only</p></body></html>
"""

    /** URLs to show the user for a given LAN address. */
    fun urls(host: String, port: Int, token: String): PreviewUrls {
        val h = if (host.contains(':')) "[$host]" else host
        val base = "http://$h:$port"
        return PreviewUrls(
            page = "$base/?$TOKEN_PARAM=$token",
            mjpeg = "$base/stream.mjpg?$TOKEN_PARAM=$token",
            snapshot = "$base/snapshot.jpg?$TOKEN_PARAM=$token"
        )
    }
}

data class PreviewUrls(val page: String, val mjpeg: String, val snapshot: String)
