package com.victorious.cam.streamout

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.victorious.cam.capture.LiveFeed
import java.util.concurrent.atomic.AtomicBoolean

/**
 * RootEncoder video source that draws the current VictorCam feed frame (from [LiveFeed]) into the
 * encoder's surface at the stream frame rate, letterboxed. When no source is live it draws a
 * "waiting for feed" card instead of freezing, so viewers see why the picture stopped.
 */
class LiveFeedVideoSource(
    private val frames: () -> Bitmap? = { LiveFeed.registry.snapshot() }
) : VideoSource() {
    private val running = AtomicBoolean(false)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var surface: Surface? = null
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 229, 255)
        textAlign = Paint.Align.CENTER
    }

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = width > 0 && height > 0 && fps > 0

    override fun start(surfaceTexture: SurfaceTexture) {
        if (!running.compareAndSet(false, true)) return
        this.surfaceTexture = surfaceTexture
        surfaceTexture.setDefaultBufferSize(width, height)
        surface = Surface(surfaceTexture)
        val t = HandlerThread("VictorCam-StreamOut-Draw").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        val intervalMs = (1000L / fps.coerceAtLeast(1))
        h.post(object : Runnable {
            override fun run() {
                if (!running.get()) return
                val started = SystemClock.uptimeMillis()
                drawFrame()
                val wait = intervalMs - (SystemClock.uptimeMillis() - started)
                h.postDelayed(this, wait.coerceAtLeast(1L))
            }
        })
    }

    private fun drawFrame() {
        val s = surface ?: return
        val canvas = try { s.lockHardwareCanvas() } catch (_: Exception) { return }
        try {
            canvas.drawColor(Color.rgb(11, 15, 26))
            val frame = frames()
            if (frame != null && !frame.isRecycled) {
                val r = FrameFit.fit(frame.width, frame.height, width, height)
                canvas.drawBitmap(frame, null, Rect(r.left, r.top, r.right, r.bottom), bitmapPaint)
                frame.recycle()
            } else {
                textPaint.textSize = height / 18f
                canvas.drawText("VictorCam: waiting for a live feed", width / 2f, height / 2f, textPaint)
            }
        } finally {
            try { s.unlockCanvasAndPost(canvas) } catch (_: Exception) { }
        }
    }

    override fun stop() {
        if (!running.compareAndSet(true, false)) return
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        try { thread?.join(500) } catch (_: InterruptedException) { }
        thread = null
        handler = null
        surface?.release()
        surface = null
    }

    override fun release() {
        stop()
    }

    override fun isRunning(): Boolean = running.get()

    /** The feed is landscape-first; never let device rotation flip the stream. */
    override fun getOrientationConfig(): OrientationForced = OrientationForced.LANDSCAPE
}
