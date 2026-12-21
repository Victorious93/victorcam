package com.victorious.cam.testpattern

import android.content.Context
import android.graphics.Bitmap
import com.victorious.cam.controller.PausableFeedSource
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.feed.FeedSourceKind
import com.victorious.cam.feed.toDefaultId
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport

/**
 * Synthetic QA / test-pattern [FeedSource]. Renders SMPTE bars, a moving grid, an orientation
 * chart, or the A/V sync clap with [TestPatternRenderer] and pushes each frame into the shared
 * [FramePipeline] at the chosen FPS, so preview, effects, live capture, stream-out and remote
 * preview all see it like any other source.
 *
 * Settings come from [TestPatternController] when a [Context] is available, otherwise from
 * [fixedConfig] (JVM tests).
 */
class TestPatternFeedSource(
    private val context: Context? = null,
    private val fixedConfig: TestPatternConfig? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : FeedSource, PausableFeedSource {

    override val id: String = FeedSourceKind.TEST_PATTERN.toDefaultId()
    override val displayName: String = "QA test pattern"
    override val description: String =
        "Synthetic diagnostic feed: colour bars, moving grid, orientation chart, A/V sync clap."

    private var pipeline: FramePipeline? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val renderer = TestPatternRenderer()
    private val fpsTracker = MeasuredFpsTracker()

    private val active = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

    @Volatile
    var framesProduced: Long = 0L
        private set

    private val beep: SyncBeepPlayer? = context?.let { SyncBeepPlayer(it) }

    fun currentConfig(): TestPatternConfig {
        val ctx = context
        val c = fixedConfig ?: if (ctx != null) TestPatternController.get(ctx).config.value else TestPatternConfig()
        return c.sanitized()
    }

    override fun bindPipeline(pipeline: FramePipeline) {
        this.pipeline = pipeline
    }

    override suspend fun start(): Result<Unit> {
        val pipe = pipeline ?: return Result.failure(IllegalStateException("Pipeline not bound"))
        if (active.get()) return Result.success(Unit)
        pipe.start()
        paused.set(false)
        framesProduced = 0L
        fpsTracker.reset()
        active.set(true)
        val cfg = currentConfig()

        if (context == null) {
            // Pure JVM unit-test path: render one frame if bitmaps are available, no loop.
            runCatching { pushFrame(pipe, cfg, 0L, -1.0) }
            publishStatus(true, statusLine())
            return Result.success(Unit)
        }

        job = scope.launch { renderLoop(pipe) }
        publishStatus(true, statusLine())
        return Result.success(Unit)
    }

    private suspend fun renderLoop(pipe: FramePipeline) {
        var startNanos = System.nanoTime()
        var frameIndex = 0L
        var pausedNanos = 0L
        var pauseBegan = 0L
        var wasPaused = false
        while (scope.isActive && active.get()) {
            if (paused.get()) {
                if (!wasPaused) {
                    pauseBegan = System.nanoTime()
                    wasPaused = true
                }
                delay(20L)
                continue
            }
            if (wasPaused) {
                pausedNanos += System.nanoTime() - pauseBegan
                wasPaused = false
                fpsTracker.reset()
            }
            val cfg = currentConfig()
            val measured = fpsTracker.record(System.nanoTime())
            val pushed = runCatching { pushFrame(pipe, cfg, frameIndex, measured) }.getOrDefault(false)
            if (pushed) framesProduced++
            if (cfg.kind == TestPatternKind.AV_SYNC && cfg.syncBeepEnabled &&
                TestPatternTiming.isSyncPoint(frameIndex, cfg.fps.fps, cfg.syncIntervalSeconds)
            ) {
                beep?.play()
            }
            frameIndex++
            val deadline = TestPatternTiming.deadlineNanos(startNanos + pausedNanos, frameIndex, cfg.fps.fps)
            val wait = deadline - System.nanoTime()
            if (wait > 0L) {
                LockSupport.parkNanos(wait)
            } else if (wait < -500_000_000L) {
                // Fell far behind (e.g. after a stall): resync the schedule instead of bursting.
                startNanos = System.nanoTime() - pausedNanos -
                    frameIndex * TestPatternTiming.frameIntervalNanos(cfg.fps.fps)
            }
        }
    }

    private fun pushFrame(pipe: FramePipeline, cfg: TestPatternConfig, frameIndex: Long, measured: Double): Boolean {
        val pixels = renderer.renderNew(cfg, TestPatternFrameInfo(frameIndex, clock(), measured))
        val bmp = Bitmap.createBitmap(pixels, cfg.width, cfg.height, Bitmap.Config.ARGB_8888)
        pipe.pushBitmap(bmp)
        if (!bmp.isRecycled) bmp.recycle()
        return true
    }

    override suspend fun stop() {
        active.set(false)
        paused.set(false)
        job?.cancel()
        job = null
        beep?.release()
        publishStatus(false, statusLine())
    }

    override fun pause() {
        if (active.get()) paused.set(true)
    }

    override fun resume() {
        paused.set(false)
    }

    fun isPaused(): Boolean = paused.get()

    override fun isActive(): Boolean = active.get()

    override fun statusLine(): String {
        val c = currentConfig()
        return when {
            !active.get() -> "Idle: QA test pattern (${c.kind.label}, ${c.resolution.label} @ ${c.fps.fps} fps)"
            paused.get() -> "QA test pattern paused"
            else -> "QA test pattern live: ${c.kind.label}, ${c.resolution.label} @ ${c.fps.fps} fps"
        }
    }

    private fun publishStatus(isActive: Boolean, status: String) {
        context?.let { TestPatternController.get(it).setActive(isActive, status) }
    }
}
