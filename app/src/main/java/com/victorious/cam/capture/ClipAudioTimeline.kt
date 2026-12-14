package com.victorious.cam.capture

/**
 * Timing for laying a user's audio file under a recorded clip: the audio loops if it is shorter
 * than the video and is cut at the video's end. Pure, so it is JVM-testable.
 *
 * @param firstPtsUs presentation time of the audio's first sample (usually 0)
 * @param audioDurationUs length of one pass over the audio, see [durationOf]
 * @param limitUs video length; no audio sample may start at or after it
 */
class ClipAudioTimeline(
    private val firstPtsUs: Long,
    val audioDurationUs: Long,
    val limitUs: Long
) {
    init {
        require(audioDurationUs > 0) { "audio has no duration" }
        require(limitUs > 0) { "video has no duration" }
    }

    /** Output time for [samplePtsUs] on pass [loop] (0-based), or null once past the video's end. */
    fun ptsFor(loop: Int, samplePtsUs: Long): Long? {
        val pts = loop * audioDurationUs + (samplePtsUs - firstPtsUs).coerceAtLeast(0L)
        return if (pts < limitUs) pts else null
    }

    /** How many passes over the audio are needed to cover the video. */
    fun passesNeeded(): Int = ((limitUs + audioDurationUs - 1) / audioDurationUs).toInt()

    companion object {
        /** AAC frame of 1024 samples at 48 kHz, used when only one sample is known. */
        const val DEFAULT_FRAME_US = 21_333L

        /** Duration of one pass: first-to-last sample plus one typical frame. 0 if there are no samples. */
        fun durationOf(samplePtsUs: List<Long>): Long {
            if (samplePtsUs.isEmpty()) return 0L
            if (samplePtsUs.size == 1) return DEFAULT_FRAME_US
            val span = samplePtsUs.last() - samplePtsUs.first()
            val frame = span / (samplePtsUs.size - 1)
            return span + frame.coerceAtLeast(1L)
        }

        /** MediaMuxer MP4 takes AAC audio as-is; other formats would need re-encoding, which this does not do. */
        fun isMuxableMime(mime: String?): Boolean = mime?.lowercase() == "audio/mp4a-latm"

        /** Limit for the whole soundtrack file so a huge file can't be walked forever (10 minutes of audio). */
        const val MAX_AUDIO_SCAN_US = 600_000_000L
    }
}
