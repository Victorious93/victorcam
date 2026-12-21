package com.victorious.cam.streamout

/** Audio sent with the stream. The live feed itself carries no sound. */
enum class StreamAudio { NONE, MICROPHONE, MIXER }

/** Picture presets offered in the UI. Bitrates are sane defaults for Wi-Fi to a local PC. */
enum class StreamQuality(val label: String, val width: Int, val height: Int, val fps: Int, val videoKbps: Int) {
    SD_480("480p 30", 854, 480, 30, 1_500),
    HD_720("720p 30", 1280, 720, 30, 3_000),
    HD_720_60("720p 60", 1280, 720, 60, 4_500),
    FHD_1080("1080p 30", 1920, 1080, 30, 6_000);
}

/**
 * Encoder settings for one stream-out session, clamped to values hardware encoders accept.
 * Pure, so JVM-testable.
 */
data class StreamOutSettings(
    val width: Int = StreamQuality.HD_720.width,
    val height: Int = StreamQuality.HD_720.height,
    val fps: Int = StreamQuality.HD_720.fps,
    val videoKbps: Int = StreamQuality.HD_720.videoKbps,
    val keyframeIntervalSec: Int = 2,
    val audio: StreamAudio = StreamAudio.NONE,
    val audioKbps: Int = 128,
    val audioSampleRate: Int = 44_100,
    val autoReconnect: Boolean = true
) {
    val videoBitrateBps: Int get() = videoKbps * 1000
    val audioBitrateBps: Int get() = audioKbps * 1000

    /** Clamped copy: even sizes within 160..1920 x 120..1080, 10..60 fps, 250..20000 kbps video. */
    fun validated(): StreamOutSettings = copy(
        width = even(width.coerceIn(MIN_WIDTH, MAX_WIDTH)),
        height = even(height.coerceIn(MIN_HEIGHT, MAX_HEIGHT)),
        fps = fps.coerceIn(MIN_FPS, MAX_FPS),
        videoKbps = videoKbps.coerceIn(MIN_VIDEO_KBPS, MAX_VIDEO_KBPS),
        keyframeIntervalSec = keyframeIntervalSec.coerceIn(1, 10),
        audioKbps = audioKbps.coerceIn(32, 320),
        audioSampleRate = if (audioSampleRate == 48_000) 48_000 else 44_100
    )

    companion object {
        const val MIN_WIDTH = 160
        const val MAX_WIDTH = 1920
        const val MIN_HEIGHT = 120
        const val MAX_HEIGHT = 1080
        const val MIN_FPS = 10
        const val MAX_FPS = 60
        const val MIN_VIDEO_KBPS = 250
        const val MAX_VIDEO_KBPS = 20_000

        fun from(quality: StreamQuality, audio: StreamAudio = StreamAudio.NONE, autoReconnect: Boolean = true) =
            StreamOutSettings(
                width = quality.width, height = quality.height, fps = quality.fps, videoKbps = quality.videoKbps,
                audio = audio, autoReconnect = autoReconnect
            ).validated()

        /**
         * Rough H.264 bitrate for a size and frame rate (about 0.1 bits per pixel per frame),
         * clamped to the encoder range and rounded to 100 kbps.
         */
        fun recommendedKbps(width: Int, height: Int, fps: Int): Int {
            val bps = width.toLong() * height * fps * 0.1
            val kbps = (bps / 1000.0).toInt()
            return ((kbps + 50) / 100 * 100).coerceIn(MIN_VIDEO_KBPS, MAX_VIDEO_KBPS)
        }

        private fun even(v: Int) = v - (v % 2)
    }
}
