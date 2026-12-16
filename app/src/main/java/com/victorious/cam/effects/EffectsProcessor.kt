package com.victorious.cam.effects

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.Closeable

/** What the effects stage last reported, for the UI. */
data class EffectsStatus(
    /** True once the person segmenter has loaded. */
    val backgroundReady: Boolean = false,
    /** A problem the user should see (segmenter unavailable, image or LUT failed to load). */
    val message: String? = null,
    /** Time the last processed frame took, in milliseconds. */
    val lastFrameMillis: Long = 0,
)

/**
 * The effects engine as one [FrameProcessor]. Order per frame:
 * framing (zoom, pan, rotate, mirror) → background (blur, colour or image behind the person)
 * → colour matrix (preset, saturation, contrast, brightness) → .cube LUT.
 *
 * Any stage that cannot run (no segmenter on this device, unreadable image or LUT) is skipped
 * and reported in [status]; the frame still goes out.
 */
class EffectsProcessor(
    private val segmenterFactory: () -> PersonSegmenter,
    private val loadBackgroundImage: (String) -> Bitmap? = { null },
    private val loadLut: (String) -> ColorLut? = { null },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
) : FrameProcessor, Closeable {
    private val _config = MutableStateFlow(EffectsConfig())
    val config: StateFlow<EffectsConfig> = _config

    private val _status = MutableStateFlow(EffectsStatus())
    val status: StateFlow<EffectsStatus> = _status

    private var segmenter: PersonSegmenter? = null
    private var segmenterError: String? = null
    private var previousMask: FloatArray? = null
    private var maskPixels = IntArray(0)

    private var bgImageUri: String? = null
    private var bgImage: Bitmap? = null

    private var lutKey: Pair<String, Float>? = null
    private var lutTable: LutTable? = null
    private var lutError: String? = null

    private var pixelBuf = IntArray(0)
    private val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun update(config: EffectsConfig) {
        _config.value = config.clamped()
    }

    @Synchronized
    override fun process(input: Bitmap): Bitmap {
        val cfg = _config.value
        if (cfg.isIdentity) return input
        val start = clock()
        val messages = ArrayList<String>(2)
        var frame = input
        if (cfg.hasGeometry) frame = replace(frame, applyGeometry(frame, cfg), input)
        if (cfg.needsSegmentation) {
            frame = replace(frame, applyBackground(frame, cfg, messages), input)
        } else {
            previousMask = null
        }
        if (cfg.hasColorMatrix) frame = replace(frame, applyColorMatrix(frame, cfg), input)
        if (cfg.hasLut) frame = replace(frame, applyLut(frame, cfg, messages), input)
        _status.value = EffectsStatus(
            backgroundReady = segmenter != null,
            message = messages.firstOrNull(),
            lastFrameMillis = clock() - start,
        )
        return frame
    }

    private fun replace(old: Bitmap, new: Bitmap, input: Bitmap): Bitmap {
        if (new !== old && old !== input && !old.isRecycled) old.recycle()
        return new
    }

    private fun applyGeometry(src: Bitmap, cfg: EffectsConfig): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val m = Matrix().apply { setValues(TransformMath.frameMatrix(src.width, src.height, cfg)) }
        canvas.drawBitmap(src, m, filterPaint)
        return out
    }

    private fun obtainSegmenter(): PersonSegmenter? {
        segmenter?.let { return it }
        if (segmenterError != null) return null
        return try {
            segmenterFactory().also { segmenter = it }
        } catch (t: Throwable) {
            segmenterError = "Background effects are unavailable on this device (" +
                (t.message ?: t.javaClass.simpleName) + ")"
            null
        }
    }

    private fun applyBackground(src: Bitmap, cfg: EffectsConfig, messages: MutableList<String>): Bitmap {
        val seg = obtainSegmenter()
        if (seg == null) {
            segmenterError?.let { messages += it }
            return src
        }
        val mask = try {
            seg.segment(src)
        } catch (t: Throwable) {
            messages += "Person detection failed: " + (t.message ?: t.javaClass.simpleName)
            return src
        }
        MaskMath.temporalBlend(previousMask, mask.confidence, TEMPORAL_KEEP)
        previousMask = mask.confidence.copyOf()
        val n = mask.width * mask.height
        if (maskPixels.size != n) maskPixels = IntArray(n)
        MaskMath.toAlphaPixels(mask.confidence, cfg.maskThreshold, cfg.edgeSoftness, maskPixels)
        val maskBmp = Bitmap.createBitmap(maskPixels, mask.width, mask.height, Bitmap.Config.ARGB_8888)

        val w = src.width
        val h = src.height
        val background = buildBackground(src, cfg, messages)
        val person = src.copy(Bitmap.Config.ARGB_8888, true)
        val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        Canvas(person).drawBitmap(maskBmp, null, Rect(0, 0, w, h), maskPaint)
        Canvas(background).drawBitmap(person, 0f, 0f, null)
        person.recycle()
        maskBmp.recycle()
        return background
    }

    private fun buildBackground(src: Bitmap, cfg: EffectsConfig, messages: MutableList<String>): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        when (cfg.background) {
            BackgroundMode.BLUR -> {
                val sw = maxOf(1, w / BLUR_DOWNSCALE)
                val sh = maxOf(1, h / BLUR_DOWNSCALE)
                val small = Bitmap.createScaledBitmap(src, sw, sh, true)
                val px = IntArray(sw * sh)
                small.getPixels(px, 0, sw, 0, 0, sw, sh)
                if (small !== src) small.recycle()
                BoxBlur.blur(px, sw, sh, BoxBlur.radiusFor(cfg.blurRadius, BLUR_DOWNSCALE), passes = 2)
                val blurred = Bitmap.createBitmap(px, sw, sh, Bitmap.Config.ARGB_8888)
                Canvas(out).drawBitmap(blurred, null, Rect(0, 0, w, h), filterPaint)
                blurred.recycle()
            }
            BackgroundMode.IMAGE -> {
                val img = backgroundImage(cfg.backgroundImageUri)
                if (img == null) {
                    messages += "Background image not loaded; using the colour instead"
                    out.eraseColor(cfg.backgroundColor)
                } else {
                    val r = TransformMath.coverCrop(img.width, img.height, w, h)
                    Canvas(out).drawBitmap(img, Rect(r[0], r[1], r[2], r[3]), Rect(0, 0, w, h), filterPaint)
                }
            }
            BackgroundMode.COLOR, BackgroundMode.NONE -> out.eraseColor(cfg.backgroundColor)
        }
        return out
    }

    private fun backgroundImage(uri: String?): Bitmap? {
        if (uri == null) return null
        if (uri != bgImageUri) {
            bgImage?.takeIf { !it.isRecycled }?.recycle()
            bgImage = try { loadBackgroundImage(uri) } catch (_: Throwable) { null }
            bgImageUri = uri
        }
        return bgImage?.takeIf { !it.isRecycled }
    }

    private fun applyColorMatrix(src: Bitmap, cfg: EffectsConfig): Bitmap {
        val matrix = ColorMatrixMath.forConfig(cfg)
        if (ColorMatrixMath.isIdentity(matrix)) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun applyLut(src: Bitmap, cfg: EffectsConfig, messages: MutableList<String>): Bitmap {
        val uri = cfg.lutUri ?: return src
        val key = uri to cfg.lutIntensity
        if (key != lutKey) {
            lutKey = key
            lutTable = null
            lutError = null
            try {
                val lut = loadLut(uri)
                if (lut == null) lutError = "LUT file could not be read" else lutTable = LutTable.bake(lut, cfg.lutIntensity)
            } catch (t: Throwable) {
                lutError = "LUT not loaded: " + (t.message ?: t.javaClass.simpleName)
            }
        }
        val table = lutTable
        if (table == null) {
            lutError?.let { messages += it }
            return src
        }
        val w = src.width
        val h = src.height
        val n = w * h
        if (pixelBuf.size < n) pixelBuf = IntArray(n)
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        out.getPixels(pixelBuf, 0, w, 0, 0, w, h)
        table.apply(pixelBuf, n)
        out.setPixels(pixelBuf, 0, w, 0, 0, w, h)
        return out
    }

    @Synchronized
    override fun close() {
        try { segmenter?.close() } catch (_: Throwable) { }
        segmenter = null
        bgImage?.takeIf { !it.isRecycled }?.recycle()
        bgImage = null
        bgImageUri = null
    }

    companion object {
        /** Background blur runs on a 1/4-size frame. */
        const val BLUR_DOWNSCALE = 4
        /** Share of the previous mask kept each frame, against edge flicker. */
        const val TEMPORAL_KEEP = 0.4f
    }
}
