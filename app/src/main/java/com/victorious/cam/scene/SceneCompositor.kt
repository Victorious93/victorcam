package com.victorious.cam.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.victorious.cam.effects.FrameProcessor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pluggable [FrameProcessor] stage that composites ordered [OverlayLayer]s onto live feed
 * frames, or replaces the outgoing frame with a rendered [StandbyScene] card when Stand-by
 * mode is active.
 *
 * Thread-safe and follows the [FrameProcessor] contract: never mutates or recycles [input].
 */
class SceneCompositor(
    private val loadImage: (String) -> Bitmap? = { null },
    private val clock: () -> Long = { System.currentTimeMillis() }
) : FrameProcessor {

    private val _scene = MutableStateFlow(SceneDefinition.default())
    val scene: StateFlow<SceneDefinition> = _scene.asStateFlow()

    private val imageLock = Any()
    private val imageCache = linkedMapOf<String, Bitmap>()

    fun update(definition: SceneDefinition) {
        _scene.value = definition.clamped()
    }

    fun clearImageCache() {
        synchronized(imageLock) {
            imageCache.values.forEach { if (!it.isRecycled) it.recycle() }
            imageCache.clear()
        }
    }

    override fun process(input: Bitmap): Bitmap {
        val def = _scene.value
        if (!def.hasActiveOutput()) return input
        val nowMs = clock()
        if (def.standby.isStandbyActive) {
            return renderStandbyCard(input.width, input.height, def.standby, nowMs)
        }
        val layers = def.visibleOrderedLayers()
        if (layers.isEmpty()) return input

        val out = input.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        for (layer in layers) {
            drawLayer(canvas, out.width, out.height, layer, nowMs)
        }
        return out
    }

    /**
     * Renders a preview frame for the Scene Composer UI, either over [base] (when live) or
     * over a dark neon-grid placeholder canvas when no live feed frame is available.
     */
    fun renderPreview(
        width: Int = 640,
        height: Int = 360,
        base: Bitmap? = null
    ): Bitmap {
        val w = width.coerceAtLeast(64)
        val h = height.coerceAtLeast(64)
        val def = _scene.value
        val nowMs = clock()
        if (def.standby.isStandbyActive) {
            return renderStandbyCard(w, h, def.standby, nowMs)
        }
        val canvasBitmap = if (base != null && !base.isRecycled) {
            Bitmap.createScaledBitmap(base, w, h, true).let { scaled ->
                if (scaled.isMutable) scaled else scaled.copy(Bitmap.Config.ARGB_8888, true).also {
                    if (scaled !== base && !scaled.isRecycled) scaled.recycle()
                }
            }
        } else {
            createPreviewBackdrop(w, h)
        }
        if (def.enabled) {
            val canvas = Canvas(canvasBitmap)
            for (layer in def.visibleOrderedLayers()) {
                drawLayer(canvas, w, h, layer, nowMs)
            }
        }
        return canvasBitmap
    }

    /** Renders a full-frame stand-by / hold card at [width] x [height]. */
    fun renderStandbyCard(
        width: Int,
        height: Int,
        standby: StandbyScene,
        nowMs: Long = clock()
    ): Bitmap {
        val w = width.coerceAtLeast(64)
        val h = height.coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val unit = minOf(w, h).toFloat()

        // Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    standby.primaryColorArgb,
                    blendDark(standby.primaryColorArgb, standby.accentColorArgb, 0.12f),
                    standby.primaryColorArgb
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Subtle outer neon border
        val margin = unit * 0.045f
        val borderRect = RectF(margin, margin, w - margin, h - margin)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (unit * 0.008f).coerceAtLeast(2f)
            shader = LinearGradient(
                borderRect.left, borderRect.top, borderRect.right, borderRect.bottom,
                standby.accentColorArgb, standby.secondaryAccentArgb,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(borderRect, unit * 0.04f, unit * 0.04f, borderPaint)

        val centerX = w / 2f
        var cursorY = h * 0.30f

        // Optional logo / Victorious neon ring
        if (standby.showLogoRing) {
            val badgeRadius = unit * 0.11f
            val customBmp = standby.customLogoUri?.let { cachedImage(it) }
            if (customBmp != null && !customBmp.isRecycled) {
                val rect = RectF(
                    centerX - badgeRadius, cursorY - badgeRadius,
                    centerX + badgeRadius, cursorY + badgeRadius
                )
                drawRoundedBitmap(canvas, customBmp, rect, badgeRadius * 0.35f, 1f)
            } else {
                drawVictoriousRing(
                    canvas, centerX, cursorY, badgeRadius,
                    standby.accentColorArgb, standby.secondaryAccentArgb, 1f
                )
            }
            cursorY += badgeRadius + unit * 0.10f
        } else {
            cursorY = h * 0.42f
        }

        // Headline
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (unit * 0.09f).coerceIn(18f, 96f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(standby.resolvedHeadline(), centerX, cursorY, headlinePaint)

        // Subtitle
        val subtitle = standby.resolvedSubtitle()
        if (subtitle.isNotBlank()) {
            cursorY += unit * 0.075f
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = SceneColors.MUTED
                textSize = (unit * 0.045f).coerceIn(12f, 44f)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(subtitle, centerX, cursorY, subPaint)
        }

        // Optional countdown pill
        val countdownText = standby.formatCountdown(nowMs)
        if (countdownText != null) {
            cursorY += unit * 0.11f
            val cdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = standby.accentColorArgb
                textSize = (unit * 0.075f).coerceIn(16f, 72f)
                typeface = Typeface.MONOSPACE
                textAlign = Paint.Align.CENTER
            }
            val tw = cdPaint.measureText(countdownText)
            val padX = unit * 0.05f
            val padY = unit * 0.028f
            val fm = cdPaint.fontMetrics
            val pillRect = RectF(
                centerX - tw / 2f - padX,
                cursorY + fm.ascent - padY,
                centerX + tw / 2f + padX,
                cursorY + fm.descent + padY
            )
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(180, 18, 24, 43)
            }
            canvas.drawRoundRect(pillRect, unit * 0.03f, unit * 0.03f, pillBg)
            val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (unit * 0.005f).coerceAtLeast(1.5f)
                color = standby.accentColorArgb
            }
            canvas.drawRoundRect(pillRect, unit * 0.03f, unit * 0.03f, pillStroke)
            canvas.drawText(countdownText, centerX, cursorY, cdPaint)
        }

        // Subtle footer tag
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(160, 148, 163, 184)
            textSize = (unit * 0.03f).coerceIn(10f, 26f)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("VictorCam · Stand-by", centerX, h - margin - unit * 0.035f, footerPaint)

        return bmp
    }

    private fun drawLayer(
        canvas: Canvas,
        w: Int,
        h: Int,
        layer: OverlayLayer,
        nowMs: Long
    ) {
        when (layer.kind) {
            OverlayLayerKind.TEXT_BANNER -> drawTextBanner(canvas, w, h, layer)
            OverlayLayerKind.CLOCK_WATERMARK -> drawClockWatermark(canvas, w, h, layer, nowMs)
            OverlayLayerKind.IMAGE_BADGE -> drawImageBadge(canvas, w, h, layer)
        }
    }

    private fun drawTextBanner(canvas: Canvas, w: Int, h: Int, layer: OverlayLayer) {
        if (layer.title.isBlank() && layer.subtitle.isBlank()) return
        val unit = minOf(w, h).toFloat()
        val scale = layer.scale
        val alphaInt = (layer.opacity * 255f).toInt().coerceIn(0, 255)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = alphaInt
            textSize = (unit * 0.052f * scale).coerceIn(12f, 120f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SceneColors.MUTED
            alpha = alphaInt
            textSize = (unit * 0.034f * scale).coerceIn(10f, 80f)
        }

        val titleW = if (layer.title.isNotBlank()) titlePaint.measureText(layer.title) else 0f
        val subW = if (layer.subtitle.isNotBlank()) subPaint.measureText(layer.subtitle) else 0f
        val padH = unit * 0.028f * scale
        val padV = unit * 0.018f * scale
        val accentW = (unit * 0.012f * scale).coerceAtLeast(4f)
        val titleH = if (layer.title.isNotBlank()) titlePaint.fontMetrics.let { it.descent - it.ascent } else 0f
        val subH = if (layer.subtitle.isNotBlank()) subPaint.fontMetrics.let { it.descent - it.ascent } else 0f
        val gap = if (layer.title.isNotBlank() && layer.subtitle.isNotBlank()) unit * 0.008f * scale else 0f

        val boxW = accentW + padH * 2.2f + maxOf(titleW, subW)
        val boxH = padV * 2f + titleH + subH + gap

        val left = (layer.x * w).coerceIn(0f, (w - boxW).coerceAtLeast(0f))
        val top = (layer.y * h).coerceIn(0f, (h - boxH).coerceAtLeast(0f))
        val rect = RectF(left, top, left + boxW, top + boxH)

        val bgAlpha = (layer.opacity * layer.pillOpacity * 255f).toInt().coerceIn(0, 255)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SceneColors.BG_DARK
            alpha = bgAlpha
        }
        val radius = (unit * 0.02f * scale).coerceAtLeast(4f)
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = layer.accentColorArgb
            alpha = alphaInt
        }
        canvas.drawRoundRect(
            RectF(left, top, left + accentW, top + boxH),
            radius * 0.5f, radius * 0.5f, accentPaint
        )

        val textX = left + accentW + padH
        var baseline = top + padV
        if (layer.title.isNotBlank()) {
            baseline -= titlePaint.fontMetrics.ascent
            canvas.drawText(layer.title, textX, baseline, titlePaint)
            baseline += titlePaint.fontMetrics.descent + gap
        }
        if (layer.subtitle.isNotBlank()) {
            baseline -= subPaint.fontMetrics.ascent
            canvas.drawText(layer.subtitle, textX, baseline, subPaint)
        }
    }

    private fun drawClockWatermark(
        canvas: Canvas,
        w: Int,
        h: Int,
        layer: OverlayLayer,
        nowMs: Long
    ) {
        val text = formatClockWatermarkText(layer, nowMs)
        if (text.isBlank()) return

        val unit = minOf(w, h).toFloat()
        val scale = layer.scale
        val alphaInt = (layer.opacity * 255f).toInt().coerceIn(0, 255)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = alphaInt
            textSize = (unit * 0.038f * scale).coerceIn(11f, 84f)
            typeface = Typeface.MONOSPACE
        }
        val tw = paint.measureText(text)
        val fm = paint.fontMetrics
        val th = fm.descent - fm.ascent
        val padH = unit * 0.024f * scale
        val padV = unit * 0.014f * scale
        val dotRadius = (unit * 0.009f * scale).coerceAtLeast(3f)
        val boxW = padH * 2f + dotRadius * 3f + tw
        val boxH = padV * 2f + th

        val (ax, ay) = layer.resolvedAnchor()
        val left = when {
            layer.corner == CornerAnchor.TOP_RIGHT || layer.corner == CornerAnchor.BOTTOM_RIGHT ->
                (ax * w - boxW).coerceIn(0f, (w - boxW).coerceAtLeast(0f))
            else ->
                (ax * w).coerceIn(0f, (w - boxW).coerceAtLeast(0f))
        }
        val top = when {
            layer.corner == CornerAnchor.BOTTOM_LEFT || layer.corner == CornerAnchor.BOTTOM_RIGHT ->
                (ay * h - boxH).coerceIn(0f, (h - boxH).coerceAtLeast(0f))
            else ->
                (ay * h).coerceIn(0f, (h - boxH).coerceAtLeast(0f))
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SceneColors.BG_DARK
            alpha = (layer.opacity * 175f).toInt().coerceIn(0, 255)
        }
        canvas.drawRoundRect(
            RectF(left, top, left + boxW, top + boxH),
            boxH * 0.45f, boxH * 0.45f, bgPaint
        )

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = layer.accentColorArgb
            alpha = alphaInt
        }
        canvas.drawCircle(left + padH + dotRadius, top + boxH / 2f, dotRadius, dotPaint)

        val baseline = top + padV - fm.ascent
        canvas.drawText(text, left + padH + dotRadius * 3f, baseline, paint)
    }

    private fun drawImageBadge(canvas: Canvas, w: Int, h: Int, layer: OverlayLayer) {
        val unit = minOf(w, h).toFloat()
        val size = (unit * 0.16f * layer.scale).coerceIn(24f, unit * 0.65f)
        val left = (layer.x * w).coerceIn(0f, (w - size).coerceAtLeast(0f))
        val top = (layer.y * h).coerceIn(0f, (h - size).coerceAtLeast(0f))
        val rect = RectF(left, top, left + size, top + size)

        val bmp = layer.imageUri?.let { cachedImage(it) }
        if (bmp != null && !bmp.isRecycled) {
            val radius = (layer.cornerRadiusDp * (unit / 360f)).coerceIn(0f, size / 2f)
            drawRoundedBitmap(canvas, bmp, rect, radius, layer.opacity)
        } else {
            drawVictoriousRing(
                canvas,
                rect.centerX(),
                rect.centerY(),
                size * 0.44f,
                SceneColors.CYAN,
                SceneColors.MAGENTA,
                layer.opacity
            )
        }
    }

    private fun drawRoundedBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        rect: RectF,
        radius: Float,
        opacity: Float
    ) {
        canvas.save()
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.clipPath(path)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (opacity * 255f).toInt().coerceIn(0, 255)
        }
        canvas.drawBitmap(bmp, null, rect, paint)
        canvas.restore()
    }

    private fun drawVictoriousRing(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        cyanArgb: Int,
        magentaArgb: Int,
        opacity: Float
    ) {
        val alphaInt = (opacity * 255f).toInt().coerceIn(0, 255)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SceneColors.BG_DARK
            alpha = (alphaInt * 0.85f).toInt().coerceIn(0, 255)
        }
        canvas.drawCircle(cx, cy, radius, fillPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (radius * 0.18f).coerceAtLeast(3f)
            alpha = alphaInt
            shader = LinearGradient(
                cx - radius, cy - radius, cx + radius, cy + radius,
                cyanArgb, magentaArgb,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius * 0.88f, ringPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = alphaInt
            textSize = radius * 0.92f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText("V", cx, baseline, textPaint)
    }

    private fun createPreviewBackdrop(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(SceneColors.BG_DARK)
        val gridPaint = Paint().apply {
            color = Color.argb(35, 0, 229, 255)
            strokeWidth = 1f
        }
        val step = (minOf(w, h) / 6f).coerceAtLeast(24f)
        var x = step
        while (x < w) {
            canvas.drawLine(x, 0f, x, h.toFloat(), gridPaint)
            x += step
        }
        var y = step
        while (y < h) {
            canvas.drawLine(0f, y, w.toFloat(), y, gridPaint)
            y += step
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 148, 163, 184)
            textSize = (minOf(w, h) * 0.048f).coerceIn(12f, 28f)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Live Feed Preview", w / 2f, h / 2f, labelPaint)
        return bmp
    }

    private fun cachedImage(uri: String): Bitmap? {
        if (uri.isBlank()) return null
        synchronized(imageLock) {
            imageCache[uri]?.takeIf { !it.isRecycled }?.let { return it }
        }
        val loaded = try {
            loadImage(uri)
        } catch (_: Throwable) {
            null
        } ?: return null
        synchronized(imageLock) {
            if (imageCache.size >= MAX_CACHED_IMAGES) {
                val eldestKey = imageCache.keys.firstOrNull()
                if (eldestKey != null) {
                    imageCache.remove(eldestKey)?.takeIf { !it.isRecycled }?.recycle()
                }
            }
            imageCache[uri] = loaded
        }
        return loaded
    }

    companion object {
        private const val MAX_CACHED_IMAGES = 6

        /** Formats the combined clock + handle watermark text safely. */
        fun formatClockWatermarkText(layer: OverlayLayer, nowMs: Long): String {
            val clockPart = if (layer.showClock) {
                try {
                    SimpleDateFormat(layer.timePattern, Locale.US).apply {
                        timeZone = TimeZone.getDefault()
                    }.format(Date(nowMs))
                } catch (_: IllegalArgumentException) {
                    SimpleDateFormat(OverlayLayer.DEFAULT_TIME_PATTERN, Locale.US).apply {
                        timeZone = TimeZone.getDefault()
                    }.format(Date(nowMs))
                }
            } else {
                ""
            }
            val handlePart = layer.handleText.trim()
            return when {
                clockPart.isNotBlank() && handlePart.isNotBlank() -> "$handlePart · $clockPart"
                clockPart.isNotBlank() -> clockPart
                else -> handlePart
            }
        }

        private fun blendDark(baseArgb: Int, tintArgb: Int, ratio: Float): Int {
            val r = ratio.coerceIn(0f, 1f)
            val red = (Color.red(baseArgb) * (1f - r) + Color.red(tintArgb) * r).toInt().coerceIn(0, 255)
            val green = (Color.green(baseArgb) * (1f - r) + Color.green(tintArgb) * r).toInt().coerceIn(0, 255)
            val blue = (Color.blue(baseArgb) * (1f - r) + Color.blue(tintArgb) * r).toInt().coerceIn(0, 255)
            return Color.argb(255, red, green, blue)
        }
    }
}
