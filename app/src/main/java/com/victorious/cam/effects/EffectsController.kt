package com.victorious.cam.effects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.flow.StateFlow

/**
 * App-wide owner of the effects engine: one [EffectsProcessor], its saved settings, and the
 * loaders for user-picked background images and .cube LUTs. Attach it to any
 * [FramePipeline]; other stages (stream-out, another source) can reuse [processor] directly.
 */
class EffectsController private constructor(private val appContext: Context) {
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val processor = EffectsProcessor(
        segmenterFactory = { LiteRtSelfieSegmenter.create(appContext) },
        loadBackgroundImage = { uri -> EffectsMedia.decodeImage(appContext, uri) },
        loadLut = { uri -> EffectsMedia.readLut(appContext, uri) },
    )

    val config: StateFlow<EffectsConfig> get() = processor.config
    val status: StateFlow<EffectsStatus> get() = processor.status

    init {
        processor.update(load())
    }

    fun update(config: EffectsConfig) {
        val c = config.clamped()
        processor.update(c)
        val editor = prefs.edit().clear()
        EffectsConfigCodec.encode(c).forEach { (k, v) -> editor.putString(k, v) }
        editor.apply()
    }

    /** Routes every frame [pipeline] receives through the effects engine. */
    fun attach(pipeline: FramePipeline) {
        pipeline.frameProcessor = processor
    }

    private fun load(): EffectsConfig =
        EffectsConfigCodec.decode(prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap())

    companion object {
        const val PREFS_NAME = "victorcam_effects"

        @Volatile
        private var instance: EffectsController? = null

        fun get(context: Context): EffectsController =
            instance ?: synchronized(this) {
                instance ?: EffectsController(context.applicationContext).also { instance = it }
            }
    }
}

/** Reads user-picked media for effects, bounded in size. */
object EffectsMedia {
    /** Longest edge a background image is decoded to. */
    const val MAX_BACKGROUND_EDGE = 1920

    /** Power-of-two BitmapFactory sample size that keeps the long edge at or under [maxEdge]. */
    fun sampleSizeFor(width: Int, height: Int, maxEdge: Int): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= maxEdge) sample *= 2
        if (maxOf(width, height) / sample > maxEdge) sample *= 2
        return sample
    }

    fun decodeImage(context: Context, uri: String): Bitmap? {
        val u = Uri.parse(uri)
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_BACKGROUND_EDGE)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    fun readLut(context: Context, uri: String): ColorLut? {
        val text = context.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
            val reader = stream.bufferedReader()
            val buf = CharArray(CubeLutParser.MAX_CHARS + 1)
            var total = 0
            while (total < buf.size) {
                val n = reader.read(buf, total, buf.size - total)
                if (n < 0) break
                total += n
            }
            require(total <= CubeLutParser.MAX_CHARS) { "LUT file is too large" }
            String(buf, 0, total)
        } ?: return null
        return CubeLutParser.parse(text)
    }
}
