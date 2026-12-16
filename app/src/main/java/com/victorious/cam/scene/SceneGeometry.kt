package com.victorious.cam.scene

import com.victorious.cam.pipeline.PipCorner
import kotlin.math.min
import kotlin.math.roundToInt

/** Integer rectangle in output pixels. Pure (no android.graphics) so it is JVM-testable. */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** How a layer fills its rectangle. */
enum class ScaleMode {
    /** Cover the rectangle, cropping the centre of the source (no bars). */
    FILL,
    /** Show the whole source inside the rectangle, with bars if the aspect differs. */
    FIT
}

/**
 * A movable, resizable picture-in-picture window, in normalised output coordinates.
 * [left] and [top] are fractions of the output width and height, [widthFraction] is a fraction
 * of the output width and [aspect] is the window's pixel aspect (width / height), so the
 * window keeps its shape on any output size. Every operation returns a clamped copy that
 * stays fully inside the output.
 */
data class PipWindow(
    val left: Float = 0.66f,
    val top: Float = 0.05f,
    val widthFraction: Float = 0.3f,
    val aspect: Float = 3f / 4f
) {
    /** Height as a fraction of the output height. */
    fun heightFraction(outW: Int, outH: Int): Float = widthFraction * outW / (aspect * outH)

    /** Copy with size, aspect and position forced into the allowed range. */
    fun clamped(outW: Int, outH: Int): PipWindow {
        require(outW > 0 && outH > 0) { "Output size must be positive" }
        val a = if (aspect.isFinite()) aspect.coerceIn(MIN_ASPECT, MAX_ASPECT) else DEFAULT_ASPECT
        // Largest width that keeps the window's height inside the output.
        val widthForFullHeight = a * outH / outW
        val maxW = min(MAX_WIDTH, widthForFullHeight)
        val minW = min(MIN_WIDTH, maxW)
        val wIn = if (widthFraction.isFinite()) widthFraction else DEFAULT_WIDTH
        val w = wIn.coerceIn(minW, maxW)
        val h = w * outW / (a * outH)
        val l = (if (left.isFinite()) left else 0f).coerceIn(0f, (1f - w).coerceAtLeast(0f))
        val t = (if (top.isFinite()) top else 0f).coerceIn(0f, (1f - h).coerceAtLeast(0f))
        return PipWindow(l, t, w, a)
    }

    /** Moves by normalised deltas (fractions of output width / height). */
    fun movedBy(dx: Float, dy: Float, outW: Int, outH: Int): PipWindow =
        copy(left = left + dx, top = top + dy).clamped(outW, outH)

    /** Scales around the window's centre (pinch), then clamps. */
    fun scaledBy(factor: Float, outW: Int, outH: Int): PipWindow {
        if (!factor.isFinite() || factor <= 0f) return clamped(outW, outH)
        val c = clamped(outW, outH)
        val h = c.heightFraction(outW, outH)
        val cx = c.left + c.widthFraction / 2f
        val cy = c.top + h / 2f
        val sized = c.copy(widthFraction = c.widthFraction * factor).clamped(outW, outH)
        val nh = sized.heightFraction(outW, outH)
        return sized.copy(left = cx - sized.widthFraction / 2f, top = cy - nh / 2f).clamped(outW, outH)
    }

    /** Sets the width (fraction of output width) keeping the centre. */
    fun withWidth(widthFraction: Float, outW: Int, outH: Int): PipWindow {
        val c = clamped(outW, outH)
        return c.scaledBy(widthFraction / c.widthFraction, outW, outH)
    }

    /** Changes the window shape keeping its centre and width where possible. */
    fun withAspect(newAspect: Float, outW: Int, outH: Int): PipWindow {
        val c = clamped(outW, outH)
        val cx = c.left + c.widthFraction / 2f
        val cy = c.top + c.heightFraction(outW, outH) / 2f
        val shaped = c.copy(aspect = newAspect).clamped(outW, outH)
        val nh = shaped.heightFraction(outW, outH)
        return shaped.copy(left = cx - shaped.widthFraction / 2f, top = cy - nh / 2f).clamped(outW, outH)
    }

    /** Snaps to a corner with [margin] as a fraction of the output's shorter side. */
    fun snappedTo(corner: PipCorner, outW: Int, outH: Int, margin: Float = DEFAULT_MARGIN): PipWindow {
        val c = clamped(outW, outH)
        val m = margin.coerceIn(0f, 0.2f)
        val shortSide = min(outW, outH).toFloat()
        val mx = m * shortSide / outW
        val my = m * shortSide / outH
        val w = c.widthFraction
        val h = c.heightFraction(outW, outH)
        val (l, t) = when (corner) {
            PipCorner.TOP_LEFT -> mx to my
            PipCorner.TOP_RIGHT -> (1f - mx - w) to my
            PipCorner.BOTTOM_LEFT -> mx to (1f - my - h)
            PipCorner.BOTTOM_RIGHT -> (1f - mx - w) to (1f - my - h)
        }
        return c.copy(left = l, top = t).clamped(outW, outH)
    }

    /** True if the normalised output point (u, v) is inside the window. */
    fun contains(u: Float, v: Float, outW: Int, outH: Int): Boolean {
        val c = clamped(outW, outH)
        val h = c.heightFraction(outW, outH)
        return u >= c.left && u <= c.left + c.widthFraction && v >= c.top && v <= c.top + h
    }

    /** Normalised point inside the window (0..1 on each axis) for an output point. */
    fun localPoint(u: Float, v: Float, outW: Int, outH: Int): Pair<Float, Float> {
        val c = clamped(outW, outH)
        val h = c.heightFraction(outW, outH)
        return ((u - c.left) / c.widthFraction).coerceIn(0f, 1f) to ((v - c.top) / h).coerceIn(0f, 1f)
    }

    fun toPixelRect(outW: Int, outH: Int): PixelRect {
        val c = clamped(outW, outH)
        val h = c.heightFraction(outW, outH)
        val l = (c.left * outW).roundToInt().coerceIn(0, outW - 1)
        val t = (c.top * outH).roundToInt().coerceIn(0, outH - 1)
        val r = ((c.left + c.widthFraction) * outW).roundToInt().coerceIn(l + 1, outW)
        val b = ((c.top + h) * outH).roundToInt().coerceIn(t + 1, outH)
        return PixelRect(l, t, r, b)
    }

    companion object {
        const val MIN_WIDTH = 0.12f
        const val MAX_WIDTH = 0.9f
        const val MIN_ASPECT = 0.4f
        const val MAX_ASPECT = 2.5f
        const val DEFAULT_ASPECT = 3f / 4f
        const val DEFAULT_WIDTH = 0.3f
        const val DEFAULT_MARGIN = 0.04f

        /** Window shapes offered in the UI: label to aspect. */
        val ASPECT_CHOICES = listOf("3:4" to 3f / 4f, "1:1" to 1f, "16:9" to 16f / 9f, "9:16" to 9f / 16f)
    }
}

/** Fill / fit maths shared by the compositor and hit testing. Pure. */
object FitMath {
    /** Part of a [srcW] x [srcH] source that covers a [dstW] x [dstH] rectangle (centre crop). */
    fun centerCrop(srcW: Int, srcH: Int, dstW: Int, dstH: Int): PixelRect {
        require(srcW > 0 && srcH > 0 && dstW > 0 && dstH > 0)
        val srcAspect = srcW.toDouble() / srcH
        val dstAspect = dstW.toDouble() / dstH
        return if (srcAspect > dstAspect) {
            val w = (srcH * dstAspect).roundToInt().coerceIn(1, srcW)
            val l = (srcW - w) / 2
            PixelRect(l, 0, l + w, srcH)
        } else {
            val h = (srcW / dstAspect).roundToInt().coerceIn(1, srcH)
            val t = (srcH - h) / 2
            PixelRect(0, t, srcW, t + h)
        }
    }

    /** Where a [srcW] x [srcH] source lands inside [dst] when fitted whole (letter / pillar box). */
    fun fitInside(srcW: Int, srcH: Int, dst: PixelRect): PixelRect {
        require(srcW > 0 && srcH > 0 && dst.width > 0 && dst.height > 0)
        val scale = min(dst.width.toDouble() / srcW, dst.height.toDouble() / srcH)
        val w = (srcW * scale).roundToInt().coerceIn(1, dst.width)
        val h = (srcH * scale).roundToInt().coerceIn(1, dst.height)
        val l = dst.left + (dst.width - w) / 2
        val t = dst.top + (dst.height - h) / 2
        return PixelRect(l, t, l + w, t + h)
    }

    /**
     * Maps a normalised point inside a [dstW] x [dstH] rectangle to the normalised point on the
     * source drawn there with [mode]. Null if the point falls on a FIT bar.
     */
    fun dstToSrc(u: Float, v: Float, srcW: Int, srcH: Int, dstW: Int, dstH: Int, mode: ScaleMode): Pair<Float, Float>? {
        return when (mode) {
            ScaleMode.FILL -> {
                val crop = centerCrop(srcW, srcH, dstW, dstH)
                val sx = crop.left + u.coerceIn(0f, 1f) * crop.width
                val sy = crop.top + v.coerceIn(0f, 1f) * crop.height
                (sx / srcW) to (sy / srcH)
            }
            ScaleMode.FIT -> {
                val fitted = fitInside(srcW, srcH, PixelRect(0, 0, dstW, dstH))
                val px = u * dstW
                val py = v * dstH
                if (px < fitted.left || px > fitted.right || py < fitted.top || py > fitted.bottom) return null
                ((px - fitted.left) / fitted.width) to ((py - fitted.top) / fitted.height)
            }
        }
    }
}
