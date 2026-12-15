package com.victorious.cam.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import android.media.ImageReader
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.victorious.cam.camera.FrameThrottle
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Plays a user-owned video file into the bitmap path of a [FramePipeline], so scenes can
 * composite it. ExoPlayer decodes into an [ImageReader] (YUV_420_888); frames are converted
 * with [YuvToArgb], rotated per the file's rotation tag, capped at [maxEdge] pixels on the long
 * side and [maxFps], and pushed as bitmaps. Muted: scene video layers carry no sound.
 *
 * Separate from the existing VideoFileFeedSource (which renders to a GL SurfaceTexture with no
 * bitmap read-back), so the main feed path is unchanged.
 */
class DecodedVideoFeedSource(
    private val context: Context? = null,
    private var uri: String? = null,
    private var loop: Boolean = true,
    private val maxEdge: Int = FramePipeline.DEFAULT_WIDTH,
    maxFps: Int = 30
) : FeedSource {
    override val id: String = "decoded_video"
    override val displayName: String = "Video file"
    override val description: String = "A video file you own, decoded for scenes (muted)."

    private var pipeline: FramePipeline? = null
    private var player: ExoPlayer? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private val throttle = FrameThrottle(maxFps)

    @Volatile
    private var active = false

    @Volatile
    private var lastError: String? = null

    private var rotation = 0
    private var yBuf = ByteArray(0)
    private var uBuf = ByteArray(0)
    private var vBuf = ByteArray(0)
    private var argb = IntArray(0)
    private var frame: Bitmap? = null

    fun setUri(value: String?, loop: Boolean = this.loop) {
        uri = value
        this.loop = loop
    }

    override fun bindPipeline(pipeline: FramePipeline) {
        this.pipeline = pipeline
    }

    override suspend fun start(): Result<Unit> {
        val u = uri
        if (u.isNullOrBlank()) return Result.failure(IllegalStateException("No video selected"))
        val pipe = pipeline ?: return Result.failure(IllegalStateException("Pipeline not bound"))
        val ctx = context
        if (ctx == null) {
            active = true
            return Result.success(Unit)
        }
        val appContext = ctx.applicationContext
        val parsed = Uri.parse(u)
        val probe = withContext(Dispatchers.IO) { runCatching { probe(appContext, parsed) } }
        val info = probe.getOrElse { e ->
            lastError = "Can't read video: ${e.message}"
            return Result.failure(IllegalStateException(lastError))
        }
        rotation = info.rotation
        pipe.start()
        return withContext(Dispatchers.Main) {
            runCatching {
                val t = HandlerThread("VictorCam-VideoReadback").also { it.start() }
                thread = t
                val r = ImageReader.newInstance(info.width, info.height, ImageFormat.YUV_420_888, 3)
                r.setOnImageAvailableListener({ rd -> onImage(rd, pipe) }, Handler(t.looper))
                reader = r
                throttle.reset(throttleFps)
                player = ExoPlayer.Builder(appContext).build().also { p ->
                    p.setMediaItem(MediaItem.fromUri(parsed))
                    p.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    p.volume = 0f
                    p.setVideoSurface(r.surface)
                    p.prepare()
                    p.playWhenReady = true
                }
                active = true
                lastError = null
            }.onFailure { e ->
                lastError = e.message
                release()
            }
        }
    }

    override suspend fun stop() {
        if (context != null) withContext(Dispatchers.Main) { release() }
        active = false
    }

    override fun isActive(): Boolean = active

    override fun statusLine(): String = when {
        active -> "Playing video (muted): ${uri}"
        lastError != null -> "Video: ${lastError}"
        else -> "Idle: pick a video"
    }

    private val throttleFps = maxFps.coerceIn(1, 60)

    private fun onImage(rd: ImageReader, pipe: FramePipeline) {
        val image = runCatching { rd.acquireLatestImage() }.getOrNull() ?: return
        image.use { img ->
            if (!throttle.shouldEmit(System.nanoTime())) return
            runCatching { pushImage(img, pipe) }
        }
    }

    private fun pushImage(img: Image, pipe: FramePipeline) {
        val planes = img.planes
        if (planes.size < 3) return
        val crop = img.cropRect
        val cw = crop.width().takeIf { it > 0 } ?: img.width
        val ch = crop.height().takeIf { it > 0 } ?: img.height
        yBuf = copyPlane(planes[0].buffer, yBuf)
        uBuf = copyPlane(planes[1].buffer, uBuf)
        vBuf = copyPlane(planes[2].buffer, vBuf)
        val step = YuvToArgb.stepFor(cw, ch, maxEdge)
        val (ow, oh) = YuvToArgb.outputSize(cw, ch, step)
        if (argb.size < ow * oh) argb = IntArray(ow * oh)
        YuvToArgb.convert(
            yBuf, planes[0].rowStride, planes[0].pixelStride,
            uBuf, vBuf, planes[1].rowStride, planes[1].pixelStride,
            crop.left, crop.top, cw, ch, step, argb
        )
        val bmp = frame?.takeIf { it.width == ow && it.height == oh && !it.isRecycled }
            ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also {
                frame?.recycle()
                frame = it
            }
        bmp.setPixels(argb, 0, ow, 0, 0, ow, oh)
        if (rotation % 360 != 0) {
            val rotated = Bitmap.createBitmap(bmp, 0, 0, ow, oh, Matrix().apply { postRotate(rotation.toFloat()) }, true)
            pipe.pushBitmap(rotated)
            if (rotated !== bmp) rotated.recycle()
        } else {
            pipe.pushBitmap(bmp)
        }
    }

    private fun copyPlane(buffer: java.nio.ByteBuffer, reuse: ByteArray): ByteArray {
        val b = buffer.duplicate()
        b.rewind()
        val n = b.remaining()
        val dst = if (reuse.size == n) reuse else ByteArray(n)
        b.get(dst, 0, n)
        return dst
    }

    private fun release() {
        runCatching { player?.release() }
        player = null
        runCatching { reader?.close() }
        reader = null
        thread?.quitSafely()
        thread = null
        frame?.let { if (!it.isRecycled) it.recycle() }
        frame = null
    }

    private data class VideoInfo(val width: Int, val height: Int, val rotation: Int)

    private fun probe(ctx: Context, uri: Uri): VideoInfo {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            for (i in 0 until ex.trackCount) {
                val fmt = ex.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/")) continue
                val w = fmt.getInteger(MediaFormat.KEY_WIDTH)
                val h = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                val rot = if (fmt.containsKey(MediaFormat.KEY_ROTATION)) fmt.getInteger(MediaFormat.KEY_ROTATION) else 0
                require(w > 0 && h > 0) { "Video has no size" }
                return VideoInfo(w, h, rot)
            }
            error("No video track")
        } finally {
            ex.release()
        }
    }
}
