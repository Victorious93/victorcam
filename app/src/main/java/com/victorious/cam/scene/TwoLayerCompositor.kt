package com.victorious.cam.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader

/**
 * Draws a base layer full-frame and a second layer in a [PipWindow], with a neon
 * cyan-to-magenta border (fleet colours). Generic: any two bitmaps, so later scenes can reuse it.
 */
class TwoLayerCompositor(
    val outputWidth: Int,
    val outputHeight: Int
) {
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()

    fun newTarget(): Bitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)

    /** Draws into [target] (must be [outputWidth] x [outputHeight]). Either layer may be null. */
    fun compose(base: Bitmap?, window: Bitmap?, config: TwoLayerSceneConfig, target: Bitmap) {
        require(target.width == outputWidth && target.height == outputHeight) { "Target size mismatch" }
        val canvas = Canvas(target)
        canvas.drawColor(BACKGROUND)
        if (base != null && !base.isRecycled) {
            drawLayer(canvas, base, PixelRect(0, 0, outputWidth, outputHeight), config.baseScale)
        }
        if (window != null && !window.isRecycled) {
            val r = config.window.toPixelRect(outputWidth, outputHeight)
            val rf = RectF(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
            val radius = minOf(r.width, r.height) * CORNER_RADIUS_FRACTION
            canvas.save()
            clipPath.reset()
            clipPath.addRoundRect(rf, radius, radius, Path.Direction.CW)
            canvas.clipPath(clipPath)
            canvas.drawColor(Color.BLACK)
            drawLayer(canvas, window, r, config.windowScale)
            canvas.restore()
            if (config.border) {
                val stroke = maxOf(2f, minOf(outputWidth, outputHeight) * 0.006f)
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = stroke
                    shader = LinearGradient(rf.left, rf.top, rf.right, rf.bottom, NEON_CYAN, NEON_MAGENTA, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(rf, radius, radius, border)
            }
        }
    }

    private fun drawLayer(canvas: Canvas, bmp: Bitmap, dst: PixelRect, mode: ScaleMode) {
        when (mode) {
            ScaleMode.FILL -> {
                val crop = FitMath.centerCrop(bmp.width, bmp.height, dst.width, dst.height)
                canvas.drawBitmap(
                    bmp,
                    Rect(crop.left, crop.top, crop.right, crop.bottom),
                    Rect(dst.left, dst.top, dst.right, dst.bottom),
                    bitmapPaint
                )
            }
            ScaleMode.FIT -> {
                val fitted = FitMath.fitInside(bmp.width, bmp.height, dst)
                canvas.drawBitmap(bmp, null, Rect(fitted.left, fitted.top, fitted.right, fitted.bottom), bitmapPaint)
            }
        }
    }

    companion object {
        val BACKGROUND = Color.rgb(0x0B, 0x0F, 0x1A)
        val NEON_CYAN = Color.rgb(0x00, 0xE5, 0xFF)
        val NEON_MAGENTA = Color.rgb(0xFF, 0x2B, 0xD6)
        private const val CORNER_RADIUS_FRACTION = 0.08f
    }
}
