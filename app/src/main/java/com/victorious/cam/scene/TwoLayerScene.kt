package com.victorious.cam.scene

/** The two layers of a [TwoLayerSceneSource]. */
enum class SceneLayer { A, B }

/**
 * Settings for a two-layer scene: one layer fills the output, the other sits in a movable,
 * resizable [window]. [windowLayer] picks which one is in the window, so "camera over media"
 * and "media over camera" are the same scene with the layers swapped.
 */
data class TwoLayerSceneConfig(
    val window: PipWindow = PipWindow(),
    val windowLayer: SceneLayer = SceneLayer.A,
    val baseScale: ScaleMode = ScaleMode.FILL,
    val windowScale: ScaleMode = ScaleMode.FILL,
    val showWindow: Boolean = true,
    val border: Boolean = true,
    /** Composite rate; clamped to 1..60. */
    val fps: Int = 30
) {
    val baseLayer: SceneLayer get() = if (windowLayer == SceneLayer.A) SceneLayer.B else SceneLayer.A
    fun swapped(): TwoLayerSceneConfig = copy(windowLayer = baseLayer)
    val frameIntervalMs: Long get() = 1000L / fps.coerceIn(1, 60)
}

/** A hit on one layer at a normalised point of that layer's source frame. */
data class LayerHit(val layer: SceneLayer, val x: Float, val y: Float)

/** Hit testing and layer roles for a two-layer scene. Pure, JVM-testable. */
object SceneLayout {
    /**
     * Which layer fills the output and which goes in the window, given which layers have a
     * frame. A lone layer always fills the output.
     */
    fun roles(config: TwoLayerSceneConfig, hasA: Boolean, hasB: Boolean): Pair<SceneLayer?, SceneLayer?> = when {
        hasA && hasB -> if (config.showWindow) config.baseLayer to config.windowLayer else config.baseLayer to null
        hasA -> SceneLayer.A to null
        hasB -> SceneLayer.B to null
        else -> null to null
    }

    /**
     * Finds the layer under the normalised output point (u, v) and maps the point onto that
     * layer's source frame (e.g. for tap-to-focus). [sizeA] / [sizeB] are the source sizes,
     * null when that layer has no frame.
     */
    fun hitTest(
        u: Float,
        v: Float,
        config: TwoLayerSceneConfig,
        outW: Int,
        outH: Int,
        sizeA: Pair<Int, Int>?,
        sizeB: Pair<Int, Int>?
    ): LayerHit? {
        val (base, inWindow) = roles(config, sizeA != null, sizeB != null)
        fun sizeOf(layer: SceneLayer) = if (layer == SceneLayer.A) sizeA else sizeB
        if (inWindow != null && config.window.contains(u, v, outW, outH)) {
            val size = sizeOf(inWindow) ?: return null
            val rect = config.window.toPixelRect(outW, outH)
            val (lx, ly) = config.window.localPoint(u, v, outW, outH)
            val p = FitMath.dstToSrc(lx, ly, size.first, size.second, rect.width, rect.height, config.windowScale)
                ?: return null
            return LayerHit(inWindow, p.first, p.second)
        }
        if (base == null) return null
        val size = sizeOf(base) ?: return null
        val p = FitMath.dstToSrc(u, v, size.first, size.second, outW, outH, config.baseScale) ?: return null
        return LayerHit(base, p.first, p.second)
    }
}
