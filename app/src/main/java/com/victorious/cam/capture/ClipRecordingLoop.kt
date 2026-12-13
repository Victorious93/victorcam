package com.victorious.cam.capture

/**
 * What a "record a clip from the live feed" request asks for, clamped to safe values.
 * Pure, so the clamping and the loop below are JVM-testable.
 */
data class ClipPlan(
    val durationMs: Long,
    val fps: Int = DEFAULT_FPS,
    /** 0 = no size limit. */
    val maxBytes: Long = 0L
) {
    val frameIntervalMs: Long get() = 1000L / fps

    companion object {
        const val DEFAULT_FPS = 30
        const val DEFAULT_DURATION_MS = 10_000L
        const val MIN_DURATION_MS = 1_000L
        const val MAX_DURATION_MS = 120_000L

        /**
         * From MediaStore.EXTRA_DURATION_LIMIT (seconds; 0 or absent means no cap asked for)
         * and MediaStore.EXTRA_SIZE_LIMIT (bytes; 0 or absent means none).
         */
        fun fromIntent(durationLimitSec: Int, sizeLimitBytes: Long): ClipPlan {
            val requested = if (durationLimitSec > 0) durationLimitSec * 1000L else DEFAULT_DURATION_MS
            return ClipPlan(
                durationMs = requested.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
                maxBytes = sizeLimitBytes.coerceAtLeast(0L)
            )
        }
    }
}

enum class ClipEnd { DURATION_REACHED, SIZE_LIMIT, STOPPED_BY_USER, FEED_LOST }

data class ClipOutcome(val frames: Int, val elapsedMs: Long, val end: ClipEnd) {
    /** A clip needs at least one frame to be a valid MP4. */
    val usable: Boolean get() = frames > 0
}

/**
 * Pulls frames from a live source at a fixed rate and hands them to a sink until the duration,
 * size limit, user stop, or a lost feed ends it. Clock, sleep, frame source and sink are injected.
 */
class ClipRecordingLoop<T>(
    private val nowMs: () -> Long,
    private val sleepMs: (Long) -> Unit,
    private val nextFrame: () -> T?,
    private val push: (T) -> Unit,
    private val sizeBytes: () -> Long,
    private val feedLostAfterMs: Long = 2_000L
) {
    fun run(plan: ClipPlan, stopRequested: () -> Boolean): ClipOutcome {
        val start = nowMs()
        var due = start
        var frames = 0
        var lostSince = -1L
        while (true) {
            val now = nowMs()
            val elapsed = now - start
            val end = when {
                stopRequested() -> ClipEnd.STOPPED_BY_USER
                elapsed >= plan.durationMs -> ClipEnd.DURATION_REACHED
                plan.maxBytes > 0 && frames > 0 && sizeBytes() >= plan.maxBytes -> ClipEnd.SIZE_LIMIT
                else -> null
            }
            if (end != null) return ClipOutcome(frames, elapsed, end)

            val frame = nextFrame()
            if (frame == null) {
                if (lostSince < 0) lostSince = now
                if (now - lostSince >= feedLostAfterMs) return ClipOutcome(frames, elapsed, ClipEnd.FEED_LOST)
            } else {
                lostSince = -1L
                push(frame)
                frames++
            }
            due += plan.frameIntervalMs
            val wait = due - nowMs()
            if (wait > 0) sleepMs(wait) else if (wait < -plan.frameIntervalMs) due = nowMs() // don't burst to catch up
        }
    }
}
