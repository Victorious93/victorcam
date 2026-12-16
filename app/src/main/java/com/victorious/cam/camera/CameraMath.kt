package com.victorious.cam.camera

/** Pure maths for the phone camera source. JVM-testable. */
object CameraMath {

    /** Normalises any rotation to 0, 90, 180 or 270. */
    fun normalizeRotation(degrees: Int): Int = ((degrees % 360) + 360) % 360 / 90 * 90

    /** Size of a [width] x [height] buffer after rotating it by [rotationDegrees]. */
    fun rotatedSize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> =
        when (normalizeRotation(rotationDegrees)) {
            90, 270 -> height to width
            else -> width to height
        }

    /**
     * Maps a normalised point on the displayed frame (rotated by [rotationDegrees] clockwise,
     * then mirrored horizontally if [mirrored]) back to the normalised point in the camera's
     * un-rotated buffer, which is what CameraX metering points expect for ImageAnalysis.
     * Inputs are clamped to 0..1.
     */
    fun displayToBuffer(x: Float, y: Float, rotationDegrees: Int, mirrored: Boolean): Pair<Float, Float> {
        val cx = x.coerceIn(0f, 1f)
        val cy = y.coerceIn(0f, 1f)
        val ux = if (mirrored) 1f - cx else cx
        return when (normalizeRotation(rotationDegrees)) {
            90 -> cy to (1f - ux)
            180 -> (1f - ux) to (1f - cy)
            270 -> (1f - cy) to ux
            else -> ux to cy
        }
    }

    /**
     * Picks the auto-exposure FPS range for [targetFps] from the ranges the device reports.
     * Prefers a fixed range [t, t]; then ranges whose top is [targetFps] (highest floor first);
     * then the narrowest range that contains it; then the range whose top is closest below it;
     * then the lowest range above it. Null if [ranges] is empty.
     */
    fun pickFpsRange(targetFps: Int, ranges: List<IntRange>): IntRange? {
        val valid = ranges.filter { it.first in 1..it.last }
        if (valid.isEmpty()) return null
        val t = targetFps.coerceIn(CameraSettings.MIN_FPS, CameraSettings.MAX_FPS)
        valid.firstOrNull { it.first == t && it.last == t }?.let { return it }
        valid.filter { it.last == t }.maxByOrNull { it.first }?.let { return it }
        valid.filter { t in it }.minByOrNull { it.last - it.first }?.let { return it }
        valid.filter { it.last < t }.maxWithOrNull(compareBy<IntRange> { it.last }.thenBy { it.first })
            ?.let { return it }
        return valid.minWithOrNull(compareBy<IntRange> { it.last }.thenByDescending { it.first })
    }
}

/**
 * Lets through at most [fps] frames per second. A 10% tolerance keeps a 30 fps camera from
 * losing frames to timestamp jitter when the target is also 30.
 */
class FrameThrottle(fps: Int = 30) {
    @Volatile
    private var intervalNanos: Long = intervalFor(fps)
    private var lastEmit: Long = NEVER

    @Synchronized
    fun reset(fps: Int) {
        intervalNanos = intervalFor(fps)
        lastEmit = NEVER
    }

    @Synchronized
    fun shouldEmit(nowNanos: Long): Boolean {
        val minGap = intervalNanos - intervalNanos / 10
        if (lastEmit == NEVER || nowNanos - lastEmit >= minGap) {
            lastEmit = nowNanos
            return true
        }
        return false
    }

    private companion object {
        const val NEVER = Long.MIN_VALUE
        fun intervalFor(fps: Int): Long = 1_000_000_000L / fps.coerceIn(1, 120)
    }
}
