package com.victorious.cam.streamout

import android.graphics.Bitmap
import android.os.SystemClock
import com.victorious.cam.capture.LiveFeed
import java.io.ByteArrayOutputStream

/**
 * Encodes the current live feed frame as JPEG for the local preview, at most every [minIntervalMs]
 * so several viewers share one encode. Returns null when no source is live.
 */
class LiveFeedJpeg(
    private val maxEdge: Int = 960,
    private val quality: Int = 70,
    private val minIntervalMs: Long = 50L
) {
    @Volatile private var cached: ByteArray? = null
    @Volatile private var cachedAt = 0L

    @Synchronized
    fun current(): ByteArray? {
        val now = SystemClock.elapsedRealtime()
        cached?.let { if (now - cachedAt < minIntervalMs) return it }
        val frame = LiveFeed.registry.snapshot() ?: return null.also { cached = null }
        return try {
            val (w, h) = FrameFit.scaledDown(frame.width, frame.height, maxEdge)
            val scaled = if (w == frame.width && h == frame.height) frame else Bitmap.createScaledBitmap(frame, w, h, true)
            val out = ByteArrayOutputStream(64 * 1024)
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== frame) scaled.recycle()
            out.toByteArray().also { cached = it; cachedAt = now }
        } finally {
            frame.recycle()
        }
    }
}
