package com.victorious.cam.effects

/** Pure helpers that turn segmentation confidences into a soft alpha mask. */
object MaskMath {
    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge0) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Person alpha (0..255) for each confidence: a smooth ramp from threshold - softness to
     * threshold + softness. Written as ARGB with black RGB, ready for a DST_IN mask bitmap.
     */
    fun toAlphaPixels(confidence: FloatArray, threshold: Float, softness: Float, out: IntArray) {
        require(out.size >= confidence.size) { "out too small" }
        val t = threshold.coerceIn(0.05f, 0.95f)
        val s = softness.coerceIn(0f, 0.5f)
        val lo = t - s
        val hi = t + s
        for (i in confidence.indices) {
            val c = confidence[i]
            val a = if (c.isNaN()) 0f else smoothstep(lo, hi, c)
            out[i] = Math.round(a * 255f).coerceIn(0, 255) shl 24
        }
    }

    /**
     * Temporal smoothing against flicker: current = keep * previous + (1 - keep) * current,
     * in place. Skipped when sizes differ or there is no previous mask.
     */
    fun temporalBlend(previous: FloatArray?, current: FloatArray, keep: Float) {
        if (previous == null || previous.size != current.size) return
        val k = keep.coerceIn(0f, 0.95f)
        for (i in current.indices) current[i] = previous[i] * k + current[i] * (1f - k)
    }
}

/** Input packing for the 256x256 selfie model: ARGB to interleaved RGB floats in 0..1. */
object SegmenterInput {
    fun fill(pixels: IntArray, out: FloatArray) {
        val need = pixels.size * 3
        require(out.size >= need) { "out needs ${need} floats" }
        var o = 0
        for (p in pixels) {
            out[o++] = ((p shr 16) and 0xFF) / 255f
            out[o++] = ((p shr 8) and 0xFF) / 255f
            out[o++] = (p and 0xFF) / 255f
        }
    }
}
