package com.victorious.cam.scene

import kotlin.math.ceil

/**
 * YUV 4:2:0 (any row / pixel stride, so NV12, NV21 and I420 layouts all work) to ARGB_8888,
 * BT.601 limited range, with optional point-sampling downscale. Pure Kotlin, JVM-testable.
 */
object YuvToArgb {

    /** Smallest integer step that brings the longer edge to [maxEdge] or below. */
    fun stepFor(width: Int, height: Int, maxEdge: Int): Int {
        require(width > 0 && height > 0 && maxEdge > 0)
        val longEdge = maxOf(width, height)
        return ceil(longEdge.toDouble() / maxEdge).toInt().coerceAtLeast(1)
    }

    fun outputSize(cropWidth: Int, cropHeight: Int, step: Int): Pair<Int, Int> =
        (cropWidth / step).coerceAtLeast(1) to (cropHeight / step).coerceAtLeast(1)

    /**
     * Converts the crop rectangle ([cropLeft], [cropTop], [cropWidth] x [cropHeight]) of a
     * YUV 4:2:0 image into [out] (row-major ARGB, size from [outputSize]). Returns the output size.
     */
    fun convert(
        y: ByteArray,
        yRowStride: Int,
        yPixelStride: Int,
        u: ByteArray,
        v: ByteArray,
        uvRowStride: Int,
        uvPixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        step: Int,
        out: IntArray
    ): Pair<Int, Int> {
        require(step >= 1)
        val (ow, oh) = outputSize(cropWidth, cropHeight, step)
        require(out.size >= ow * oh) { "Output buffer too small" }
        for (oy in 0 until oh) {
            val sy = cropTop + oy * step
            val yRow = sy * yRowStride
            val uvRow = (sy shr 1) * uvRowStride
            val outRow = oy * ow
            for (ox in 0 until ow) {
                val sx = cropLeft + ox * step
                val yIndex = yRow + sx * yPixelStride
                val uvIndex = uvRow + (sx shr 1) * uvPixelStride
                val yy = (y.getOrElse(yIndex) { Y_BLACK }.toInt() and 0xFF) - 16
                val uu = (u.getOrElse(uvIndex) { UV_NEUTRAL }.toInt() and 0xFF) - 128
                val vv = (v.getOrElse(uvIndex) { UV_NEUTRAL }.toInt() and 0xFF) - 128
                out[outRow + ox] = argb(yy, uu, vv)
            }
        }
        return ow to oh
    }

    private const val Y_BLACK: Byte = 16
    private const val UV_NEUTRAL: Byte = -128

    /** BT.601 limited range, fixed point (x1024, rounded). Inputs are Y-16, U-128, V-128. */
    fun argb(y: Int, u: Int, v: Int): Int {
        val c = 1192 * y.coerceAtLeast(0) + 512
        val r = clamp((c + 1634 * v) shr 10)
        val g = clamp((c - 833 * v - 400 * u) shr 10)
        val b = clamp((c + 2066 * u) shr 10)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun clamp(x: Int): Int = if (x < 0) 0 else if (x > 255) 255 else x
}
