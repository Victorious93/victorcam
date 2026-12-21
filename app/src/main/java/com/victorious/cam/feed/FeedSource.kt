package com.victorious.cam.feed

import com.victorious.cam.pipeline.FramePipeline

/**
 * Contract for an OBS-style virtual camera feed source.
 * Sources render into a shared [FramePipeline] Surface / bitmap path.
 */
interface FeedSource {
    val id: String
    val displayName: String
    val description: String

    fun bindPipeline(pipeline: FramePipeline)

    /** Prepare the source (open file, acquire projection, etc.). */
    suspend fun start(): Result<Unit>

    /** Tear down resources. */
    suspend fun stop()

    /** Whether the source is currently producing frames. */
    fun isActive(): Boolean

    /** Human-readable status for the preview UI. */
    fun statusLine(): String
}

enum class FeedSourceKind {
    VIDEO_FILE,
    IMAGE,
    LOOPING_CLIP,
    SCREEN_REGION,
    NETWORK_STREAM,
    /** Logical multi-source PiP / grid mixer output. */
    MULTI_FEED_MIX,
    /**
     * Optional PC-side path: phone camera via scrcpy 2.x + v4l2loopback.
     * Does not push frames into the on-device [FramePipeline].
     */
    SCRCPY_CAMERA,
    /**
     * Optional PC-side path: phone screen-mirror via scrcpy + v4l2loopback.
     * Does not push frames into the on-device [FramePipeline].
     */
    SCRCPY_SCREEN_MIRROR,
    /** This phone's own camera through CameraX, in VictorCam's process (camera/ package). */
    PHONE_CAMERA,
    /** Another phone running VictorCam in Remote Camera Host mode (remotecam/ package). */
    REMOTE_CAMERA,
    /** Synthetic QA / test-pattern feed (testpattern/ package). */
    TEST_PATTERN
}

fun FeedSourceKind.toDefaultId(): String = when (this) {
    FeedSourceKind.VIDEO_FILE -> "video_file"
    FeedSourceKind.IMAGE -> "image"
    FeedSourceKind.LOOPING_CLIP -> "looping_clip"
    FeedSourceKind.SCREEN_REGION -> "screen_region"
    FeedSourceKind.NETWORK_STREAM -> "network_stream"
    FeedSourceKind.MULTI_FEED_MIX -> "multi_feed_mix"
    FeedSourceKind.SCRCPY_CAMERA -> "scrcpy_camera"
    FeedSourceKind.SCRCPY_SCREEN_MIRROR -> "scrcpy_screen_mirror"
    FeedSourceKind.PHONE_CAMERA -> "phone_camera"
    FeedSourceKind.REMOTE_CAMERA -> "remote_camera"
    FeedSourceKind.TEST_PATTERN -> "test_pattern"
}
