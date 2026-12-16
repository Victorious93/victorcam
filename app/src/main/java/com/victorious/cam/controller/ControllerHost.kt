package com.victorious.cam.controller

data class SourceChoice(val id: String, val name: String)

/** Thrown (as a failed Result) when an action needs VictorCam's own screen, for example a screen-capture consent. */
class NeedsAppException(message: String) : Exception(message)

/**
 * What the live controller drives. The main screen registers one while it holds a feed.
 * Android-free so [FeedController] can be unit tested with a fake.
 */
interface ControllerHost {
    fun sources(): List<SourceChoice>
    fun currentSourceId(): String
    fun isFeedRunning(): Boolean

    suspend fun startCurrent(): Result<Unit>
    suspend fun stopCurrent()
    suspend fun pauseCurrent()
    suspend fun resumeCurrent(): Result<Unit>
    suspend fun blank()
    suspend fun unblank(): Result<Unit>

    /** Stops the current source, selects [sourceId] with the current inputs and starts it. */
    suspend fun selectAndStart(sourceId: String): Result<Unit>

    fun captureSettings(): Map<String, String>

    /** Restores source and settings from a preset and starts the feed. */
    suspend fun restoreAndStart(settings: Map<String, String>): Result<Unit>
}
