package com.victorious.cam.effects

import android.graphics.Bitmap

/**
 * One frame-processing stage that sits between a feed source and every consumer of
 * [com.victorious.cam.pipeline.FramePipeline] (preview, camera-intent capture, the shared
 * frame transport, and any future stream-out). Sources and consumers do not need to know
 * which stages exist.
 *
 * Contract:
 * - [process] must not recycle or mutate [input].
 * - It returns either [input] itself (nothing to do) or a new bitmap that the caller owns.
 * - Implementations must be safe to call from any thread.
 */
fun interface FrameProcessor {
    fun process(input: Bitmap): Bitmap

    companion object {
        /** Passes frames through untouched. */
        val IDENTITY: FrameProcessor = FrameProcessor { it }

        /**
         * Runs [processor] and falls back to [input] if it throws, so a broken effect never
         * takes the feed down.
         */
        fun runSafely(processor: FrameProcessor, input: Bitmap): Bitmap =
            try {
                processor.process(input)
            } catch (_: Throwable) {
                input
            }
    }
}

/** Runs stages in order, recycling intermediate bitmaps it created along the way. */
class FrameProcessorChain(stages: List<FrameProcessor>) : FrameProcessor {
    private val stages = stages.toList()

    val size: Int get() = stages.size

    override fun process(input: Bitmap): Bitmap {
        var current = input
        for (stage in stages) {
            val next = stage.process(current)
            if (next !== current && current !== input && !current.isRecycled) current.recycle()
            current = next
        }
        return current
    }
}
