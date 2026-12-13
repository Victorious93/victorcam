package com.victorious.cam.capture

/** Pure sizing / naming helpers for camera-intent results. JVM-testable. */
object CaptureMath {

    /** Largest edge VictorCam writes for a still; keeps memory bounded on huge photos. */
    const val MAX_STILL_EDGE = 4096

    /** Edge of the small "data" thumbnail returned when the caller gave no EXTRA_OUTPUT. */
    const val THUMBNAIL_EDGE = 320

    const val JPEG_QUALITY = 92

    data class Size(val width: Int, val height: Int)

    /** Power-of-two BitmapFactory sample size so the decoded image is at least [maxEdge]/2 on its long edge. */
    fun sampleSize(srcWidth: Int, srcHeight: Int, maxEdge: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || maxEdge <= 0) return 1
        var sample = 1
        val longEdge = maxOf(srcWidth, srcHeight)
        while (longEdge / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

    /** Scales (down only) to fit [maxEdge] on the long side, keeping the aspect ratio. */
    fun fitWithin(width: Int, height: Int, maxEdge: Int): Size {
        if (width <= 0 || height <= 0) return Size(1, 1)
        val longEdge = maxOf(width, height)
        if (longEdge <= maxEdge) return Size(width, height)
        val scale = maxEdge.toDouble() / longEdge
        return Size(
            maxOf(1, Math.round(width * scale).toInt()),
            maxOf(1, Math.round(height * scale).toInt())
        )
    }

    /** Max long edge of a recorded live-feed clip. */
    const val MAX_CLIP_EDGE = 1280

    /** H.264 needs even dimensions: fit within [maxEdge], then round each side down to even (min 2). */
    fun evenClipSize(width: Int, height: Int, maxEdge: Int = MAX_CLIP_EDGE): Size {
        val fit = fitWithin(width, height, maxEdge)
        return Size(maxOf(2, fit.width and 1.inv()), maxOf(2, fit.height and 1.inv()))
    }

    /** Degrees to rotate for an EXIF orientation tag (mirrored variants rotate the same way, unflipped). */
    fun rotationForExif(orientation: Int): Int = when (orientation) {
        3, 4 -> 180
        5, 6 -> 90
        7, 8 -> 270
        else -> 0
    }

    /** File extension for a returned clip, from its MIME type. */
    fun videoExtension(mime: String?): String = when (mime?.lowercase()) {
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        "video/3gpp" -> "3gp"
        "video/quicktime" -> "mov"
        else -> "mp4"
    }

    /** Result files older than [maxAgeMs] that should be deleted from the share cache. */
    fun staleFiles(files: Map<String, Long>, nowMs: Long, maxAgeMs: Long): List<String> =
        files.filter { (_, modified) -> nowMs - modified > maxAgeMs }.keys.sorted()
}
