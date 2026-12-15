package com.victorious.cam.effects

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure 2D affine maths for zoom, pan, rotate and mirror.
 *
 * Matrices are row-major 3x3 float arrays in the same layout as
 * android.graphics.Matrix.setValues: [scaleX, skewX, transX, skewY, scaleY, transY, 0, 0, 1].
 * They map a source pixel position to its position in the output frame (same size as the
 * source).
 */
object TransformMath {
    fun identity(): FloatArray = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    fun translate(tx: Float, ty: Float) = floatArrayOf(1f, 0f, tx, 0f, 1f, ty, 0f, 0f, 1f)

    fun scale(sx: Float, sy: Float) = floatArrayOf(sx, 0f, 0f, 0f, sy, 0f, 0f, 0f, 1f)

    /** Clockwise on screen (y grows downward), like android.graphics.Matrix.setRotate. */
    fun rotate(degrees: Float): FloatArray {
        val r = Math.toRadians(degrees.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return floatArrayOf(c, -s, 0f, s, c, 0f, 0f, 0f, 1f)
    }

    /** a · b (b is applied first). */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(9)
        for (row in 0 until 3) for (col in 0 until 3) {
            var sum = 0f
            for (k in 0 until 3) sum += a[row * 3 + k] * b[k * 3 + col]
            out[row * 3 + col] = sum
        }
        return out
    }

    fun mapPoint(m: FloatArray, x: Float, y: Float): Pair<Float, Float> =
        (m[0] * x + m[1] * y + m[2]) to (m[3] * x + m[4] * y + m[5])

    /** Inverse of an affine matrix, or null when it is singular. */
    fun invert(m: FloatArray): FloatArray? {
        val det = m[0] * m[4] - m[1] * m[3]
        if (abs(det) < 1e-9f) return null
        val inv = 1f / det
        val a = m[4] * inv
        val b = -m[1] * inv
        val d = -m[3] * inv
        val e = m[0] * inv
        val c = -(a * m[2] + b * m[5])
        val f = -(d * m[2] + e * m[5])
        return floatArrayOf(a, b, c, d, e, f, 0f, 0f, 1f)
    }

    /**
     * Smallest uniform scale at which a [width]x[height] frame rotated by [degrees] still
     * covers the whole [width]x[height] output, so no empty corners show.
     */
    fun coverScale(width: Int, height: Int, degrees: Float): Float {
        if (width <= 0 || height <= 0) return 1f
        val r = Math.toRadians(degrees.toDouble())
        val c = abs(cos(r)).toFloat()
        val s = abs(sin(r)).toFloat()
        val w = width.toFloat()
        val h = height.toFloat()
        return maxOf((w * c + h * s) / w, (w * s + h * c) / h, 1f)
    }

    /** Largest pan offset in pixels along a [dimension] scaled by [scale] (0 when scale <= 1). */
    fun maxPanOffset(dimension: Int, scale: Float): Float =
        if (scale <= 1f) 0f else dimension * (scale - 1f) / 2f

    /** Effective uniform scale (zoom times rotation fill) for [config]. */
    fun effectiveScale(width: Int, height: Int, config: EffectsConfig): Float {
        val c = config.clamped()
        val fill = if (c.fillOnRotate) coverScale(width, height, c.rotationDegrees) else 1f
        return c.zoom * fill
    }

    /**
     * Full source-to-output matrix for [config]: mirror, then rotate, then scale about the
     * frame centre, then pan.
     */
    fun frameMatrix(width: Int, height: Int, config: EffectsConfig): FloatArray {
        val c = config.clamped()
        val cx = width / 2f
        val cy = height / 2f
        val s = effectiveScale(width, height, c)
        val panX = -c.panX * maxPanOffset(width, s)
        val panY = -c.panY * maxPanOffset(height, s)
        var m = translate(-cx, -cy)
        m = multiply(scale(if (c.mirrorHorizontal) -1f else 1f, if (c.mirrorVertical) -1f else 1f), m)
        m = multiply(rotate(c.rotationDegrees), m)
        m = multiply(scale(s, s), m)
        m = multiply(translate(cx + panX, cy + panY), m)
        return m
    }
    /**
     * Centre crop of a [srcW]x[srcH] image that fills a [dstW]x[dstH] frame without stretching,
     * as [left, top, right, bottom] in image pixels.
     */
    fun coverCrop(srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return intArrayOf(0, 0, maxOf(srcW, 0), maxOf(srcH, 0))
        val srcAspect = srcW.toDouble() / srcH
        val dstAspect = dstW.toDouble() / dstH
        return if (srcAspect > dstAspect) {
            val w = Math.round(srcH * dstAspect).toInt().coerceIn(1, srcW)
            val left = (srcW - w) / 2
            intArrayOf(left, 0, left + w, srcH)
        } else {
            val h = Math.round(srcW / dstAspect).toInt().coerceIn(1, srcH)
            val top = (srcH - h) / 2
            intArrayOf(0, top, srcW, top + h)
        }
    }
}
