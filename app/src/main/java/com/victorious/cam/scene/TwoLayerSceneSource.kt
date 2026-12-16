package com.victorious.cam.scene

import android.graphics.Bitmap
import com.victorious.cam.capture.LiveFeed
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * A [FeedSource] that combines two other sources: each child renders into its own private
 * [FramePipeline], and a loop composites them with [TwoLayerCompositor] into the pipeline this
 * scene is bound to (the one the preview, capture intent and recorder read).
 *
 * Generic on purpose: the phone camera + media PiP is one use; later scenes can pass any two
 * sources. Children that only render to a GL surface (not the bitmap path) show as empty.
 */
class TwoLayerSceneSource(
    override val id: String = "two_layer_scene",
    override val displayName: String = "Two-layer scene",
    override val description: String = "Two sources, one full-frame and one in a movable window.",
    private val outputWidth: Int = FramePipeline.DEFAULT_WIDTH,
    private val outputHeight: Int = FramePipeline.DEFAULT_HEIGHT
) : FeedSource {

    /** Read by the composite loop on every frame, so UI changes (drag, pinch) apply live. */
    @Volatile
    var config: TwoLayerSceneConfig = TwoLayerSceneConfig()

    @Volatile
    var layerA: FeedSource? = null
        private set

    @Volatile
    var layerB: FeedSource? = null
        private set

    /** Last source frame sizes, for hit testing (tap-to-focus). */
    @Volatile
    var lastSizeA: Pair<Int, Int>? = null
        private set

    @Volatile
    var lastSizeB: Pair<Int, Int>? = null
        private set

    private val pipeA = FramePipeline(outputWidth, outputHeight)
    private val pipeB = FramePipeline(outputWidth, outputHeight)
    private val compositor = TwoLayerCompositor(outputWidth, outputHeight)
    private var output: FramePipeline? = null
    private var scope: CoroutineScope? = null
    private var loop: Job? = null

    @Volatile
    private var active = false

    @Volatile
    private var lastError: String? = null

    override fun bindPipeline(pipeline: FramePipeline) {
        output = pipeline
    }

    /** Sets the two layers. Only while stopped. [a] is required to start; [b] is optional. */
    fun setLayers(a: FeedSource?, b: FeedSource?) {
        check(!active) { "Stop the scene before changing its layers" }
        layerA = a?.also { it.bindPipeline(pipeA) }
        layerB = b?.also { it.bindPipeline(pipeB) }
    }

    override suspend fun start(): Result<Unit> {
        if (active) return Result.success(Unit)
        val out = output ?: return Result.failure(IllegalStateException("Pipeline not bound"))
        val a = layerA
        val b = layerB
        if (a == null && b == null) return Result.failure(IllegalStateException("Scene has no layers"))
        out.start()
        a?.start()?.onFailure { e ->
            lastError = e.message
            stopChildren()
            return Result.failure(e)
        }
        b?.start()?.onFailure { e ->
            lastError = e.message
            stopChildren()
            return Result.failure(e)
        }
        // Children register their private pipelines as the live feed when they start; the
        // composite is what other apps should get, so take the registry back.
        LiveFeed.registry.register(out)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = s
        loop = s.launch { compositeLoop(out) }
        active = true
        lastError = null
        return Result.success(Unit)
    }

    override suspend fun stop() {
        loop?.cancel()
        loop = null
        scope = null
        stopChildren()
        if (active) runCatching { output?.pushPlaceholder("Scene stopped") }
        active = false
    }

    override fun isActive(): Boolean = active

    override fun statusLine(): String = when {
        active -> "Scene live: ${layerA?.displayName ?: "-"} + ${layerB?.displayName ?: "-"}"
        lastError != null -> "Scene failed: ${lastError}"
        else -> "Idle"
    }

    /** See [SceneLayout.hitTest]. */
    fun hitTest(u: Float, v: Float): LayerHit? =
        SceneLayout.hitTest(u, v, config, outputWidth, outputHeight, lastSizeA, lastSizeB)

    private suspend fun stopChildren() {
        runCatching { layerA?.stop() }
        runCatching { layerB?.stop() }
        pipeA.stop()
        pipeB.stop()
        lastSizeA = null
        lastSizeB = null
    }

    private suspend fun CoroutineScope.compositeLoop(out: FramePipeline) {
        val target = compositor.newTarget()
        var placeholderShown = false
        try {
            while (isActive) {
                val started = System.nanoTime()
                val cfg = config
                val fa = if (layerA != null && pipeA.isLive) pipeA.latestFrame() else null
                val fb = if (layerB != null && pipeB.isLive) pipeB.latestFrame() else null
                lastSizeA = fa?.let { it.width to it.height }
                lastSizeB = fb?.let { it.width to it.height }
                if (fa == null && fb == null) {
                    if (!placeholderShown) {
                        out.pushPlaceholder("Waiting for scene sources")
                        placeholderShown = true
                    }
                } else {
                    placeholderShown = false
                    val (baseLayer, windowLayer) = SceneLayout.roles(cfg, fa != null, fb != null)
                    compositor.compose(pick(baseLayer, fa, fb), pick(windowLayer, fa, fb), cfg, target)
                    out.pushBitmap(target)
                }
                fa?.recycleQuietly()
                fb?.recycleQuietly()
                val spentMs = (System.nanoTime() - started) / 1_000_000
                delay((cfg.frameIntervalMs - spentMs).coerceAtLeast(1L))
            }
        } finally {
            target.recycleQuietly()
        }
    }

    private fun pick(layer: SceneLayer?, a: Bitmap?, b: Bitmap?): Bitmap? = when (layer) {
        SceneLayer.A -> a
        SceneLayer.B -> b
        null -> null
    }

    private fun Bitmap.recycleQuietly() {
        if (!isRecycled) recycle()
    }
}
