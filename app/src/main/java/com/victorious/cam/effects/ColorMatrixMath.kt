package com.victorious.cam.effects

/**
 * Pure 4x5 colour matrices in android.graphics.ColorMatrix layout (row-major, offsets in the
 * 0..255 range):
 *
 *     R' = a*R + b*G + c*B + d*A + e
 *     G' = f*R + g*G + h*B + i*A + j
 *     B' = k*R + l*G + m*B + n*A + o
 *     A' = p*R + q*G + r*B + s*A + t
 */
object ColorMatrixMath {
    private const val LR = 0.2126f
    private const val LG = 0.7152f
    private const val LB = 0.0722f

    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun isIdentity(m: FloatArray, eps: Float = 1e-4f): Boolean {
        val id = identity()
        return m.indices.all { kotlin.math.abs(m[it] - id[it]) <= eps }
    }

    /** a ∘ b: apply [b] first, then [a]. */
    fun concat(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            for (col in 0 until 5) {
                var sum = if (col == 4) a[row * 5 + 4] else 0f
                for (k in 0 until 4) sum += a[row * 5 + k] * b[k * 5 + col]
                out[row * 5 + col] = sum
            }
        }
        return out
    }

    /** Blend between identity (t = 0) and [m] (t = 1). */
    fun lerpFromIdentity(m: FloatArray, t: Float): FloatArray {
        val k = t.coerceIn(0f, 1f)
        val id = identity()
        return FloatArray(20) { id[it] + (m[it] - id[it]) * k }
    }

    fun scaleChannels(r: Float, g: Float, b: Float, offR: Float = 0f, offG: Float = 0f, offB: Float = 0f) =
        floatArrayOf(
            r, 0f, 0f, 0f, offR,
            0f, g, 0f, 0f, offG,
            0f, 0f, b, 0f, offB,
            0f, 0f, 0f, 1f, 0f,
        )

    /** 0 = grey, 1 = unchanged, >1 = more saturated (Rec. 709 luma weights). */
    fun saturation(s: Float): FloatArray {
        val inv = 1f - s
        val r = LR * inv
        val g = LG * inv
        val b = LB * inv
        return floatArrayOf(
            r + s, g, b, 0f, 0f,
            r, g + s, b, 0f, 0f,
            r, g, b + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Scales around mid-grey (128). */
    fun contrast(c: Float): FloatArray {
        val off = 128f * (1f - c)
        return scaleChannels(c, c, c, off, off, off)
    }

    /** -1..1 maps to an offset of -128..128. */
    fun brightness(b: Float): FloatArray {
        val off = b * 128f
        return scaleChannels(1f, 1f, 1f, off, off, off)
    }

    fun preset(p: ColorPreset): FloatArray = when (p) {
        ColorPreset.NONE -> identity()
        ColorPreset.WARM -> scaleChannels(1.08f, 1.0f, 0.86f, 8f, 2f, -4f)
        ColorPreset.COOL -> scaleChannels(0.9f, 1.0f, 1.1f, -4f, 2f, 10f)
        ColorPreset.VIVID -> concat(contrast(1.1f), saturation(1.45f))
        ColorPreset.FADE -> concat(scaleChannels(0.82f, 0.82f, 0.82f, 30f, 30f, 34f), saturation(0.8f))
        ColorPreset.MONO -> saturation(0f)
        ColorPreset.NOIR -> concat(contrast(1.35f), saturation(0f))
        ColorPreset.SEPIA -> floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        // Fleet look: pushes toward cyan #00E5FF and magenta #FF2BD6, pulls green down.
        ColorPreset.NEON -> concat(scaleChannels(1.1f, 0.88f, 1.16f, 6f, -2f, 14f), saturation(1.3f))
    }

    /**
     * Matrix for every colour setting in [config]: preset (scaled by its intensity), then
     * saturation, contrast and brightness.
     */
    fun forConfig(config: EffectsConfig): FloatArray {
        val c = config.clamped()
        var m = lerpFromIdentity(preset(c.preset), c.presetIntensity)
        m = concat(saturation(c.saturation), m)
        m = concat(contrast(c.contrast), m)
        m = concat(brightness(c.brightness), m)
        return m
    }

    /** Applies [m] to one ARGB pixel with clamping; matches ColorMatrixColorFilter maths. */
    fun applyToPixel(m: FloatArray, argb: Int): Int {
        val a = (argb ushr 24) and 0xFF
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        fun row(i: Int): Int {
            val v = m[i * 5] * r + m[i * 5 + 1] * g + m[i * 5 + 2] * b + m[i * 5 + 3] * a + m[i * 5 + 4]
            return Math.round(v).coerceIn(0, 255)
        }
        return (row(3) shl 24) or (row(0) shl 16) or (row(1) shl 8) or row(2)
    }
}
