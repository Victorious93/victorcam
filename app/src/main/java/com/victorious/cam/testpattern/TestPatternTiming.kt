package com.victorious.cam.testpattern

import java.util.Locale

/** Per-frame information the renderer burns into the HUD. */
data class TestPatternFrameInfo(
    val frameIndex: Long,
    /** Wall-clock time in epoch milliseconds when the frame was produced. */
    val wallClockMs: Long,
    /** Measured output rate, or a negative value when not yet known. */
    val measuredFps: Double
)

/** Pure timing and HUD formatting math for the test pattern. */
object TestPatternTiming {

    /** Nominal interval between frames in nanoseconds. */
    fun frameIntervalNanos(fps: Int): Long = 1_000_000_000L / fps.coerceAtLeast(1)

    /** Absolute deadline of frame [frameIndex] relative to [startNanos]. */
    fun deadlineNanos(startNanos: Long, frameIndex: Long, fps: Int): Long =
        startNanos + frameIndex.coerceAtLeast(0L) * frameIntervalNanos(fps)

    /** Number of frames in one A/V sync period (never less than 1). */
    fun syncPeriodFrames(fps: Int, intervalSeconds: Int): Long =
        (fps.coerceAtLeast(1).toLong() * intervalSeconds.coerceIn(1, 2)).coerceAtLeast(1L)

    /** How many frames the visual flash stays on: about 100 ms, at least one frame. */
    fun flashLengthFrames(fps: Int): Long =
        Math.round(fps.coerceAtLeast(1) / 10.0).coerceAtLeast(1L)

    /** True when [frameIndex] falls inside the flash at the start of a sync period. */
    fun isFlashFrame(frameIndex: Long, fps: Int, intervalSeconds: Int): Boolean {
        if (frameIndex < 0L) return false
        val period = syncPeriodFrames(fps, intervalSeconds)
        return frameIndex % period < flashLengthFrames(fps)
    }

    /** True on the first frame of each sync period (the clap moment). */
    fun isSyncPoint(frameIndex: Long, fps: Int, intervalSeconds: Int): Boolean {
        if (frameIndex < 0L) return false
        return frameIndex % syncPeriodFrames(fps, intervalSeconds) == 0L
    }

    /** Zero-based index of the sync period containing [frameIndex]. */
    fun syncIndex(frameIndex: Long, fps: Int, intervalSeconds: Int): Long {
        if (frameIndex < 0L) return 0L
        return frameIndex / syncPeriodFrames(fps, intervalSeconds)
    }

    /** Offset of the sync flash from the start of the stream, in milliseconds. */
    fun syncOffsetMs(syncIndex: Long, intervalSeconds: Int): Long =
        syncIndex.coerceAtLeast(0L) * intervalSeconds.coerceIn(1, 2) * 1000L

    fun formatFrameCounter(frameIndex: Long): String =
        "FRAME " + String.format(Locale.US, "%08d", frameIndex.coerceAtLeast(0L))

    /** Wall clock as HH:MM:SS.mmm in UTC plus the raw epoch milliseconds. */
    fun formatTimestamp(wallClockMs: Long): String {
        val ms = wallClockMs.coerceAtLeast(0L)
        val dayMs = ms % 86_400_000L
        val h = dayMs / 3_600_000L
        val m = (dayMs / 60_000L) % 60L
        val s = (dayMs / 1000L) % 60L
        val millis = dayMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d UTC (%d)", h, m, s, millis, ms)
    }

    fun formatFps(measuredFps: Double, targetFps: Int): String =
        if (measuredFps < 0.0 || measuredFps.isNaN()) {
            String.format(Locale.US, "FPS --.- / %d", targetFps)
        } else {
            String.format(Locale.US, "FPS %.1f / %d", measuredFps, targetFps)
        }

    fun formatResolution(resolution: TestPatternResolution, fps: Int): String =
        "${resolution.width}X${resolution.height} ${resolution.aspectLabel} ${fps}FPS"

    /**
     * Position of the bouncing target along one axis, in pixels, as a triangle wave over
     * [frameIndex]. [span] is the travel distance and [periodFrames] a full back-and-forth.
     */
    fun bouncePosition(frameIndex: Long, periodFrames: Long, span: Int): Int {
        if (span <= 0) return 0
        val period = periodFrames.coerceAtLeast(2L)
        val phase = ((frameIndex % period) + period) % period
        val half = period / 2.0
        val tri = if (phase < half) phase / half else (period - phase) / (period - half)
        return Math.round(tri * span).toInt().coerceIn(0, span)
    }
}

/** Rolling measurement of the real output frame rate. Not thread-safe; guard externally. */
class MeasuredFpsTracker(private val windowSize: Int = 30) {
    private val stamps = ArrayDeque<Long>()

    fun reset() = stamps.clear()

    /** Records a frame at [nowNanos] and returns the measured FPS, or -1 if not yet known. */
    fun record(nowNanos: Long): Double {
        stamps.addLast(nowNanos)
        while (stamps.size > windowSize.coerceAtLeast(2)) stamps.removeFirst()
        if (stamps.size < 2) return -1.0
        val span = stamps.last() - stamps.first()
        if (span <= 0L) return -1.0
        return (stamps.size - 1) * 1_000_000_000.0 / span
    }
}
