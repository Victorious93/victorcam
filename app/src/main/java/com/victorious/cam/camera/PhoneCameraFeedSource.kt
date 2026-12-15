package com.victorious.cam.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.feed.FeedSourceKind
import com.victorious.cam.feed.toDefaultId
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * This phone's own front or back camera as a normal [FeedSource], using CameraX inside
 * VictorCam's process. Frames come from an [ImageAnalysis] use case (RGBA), are rotated
 * upright (and mirrored for the front camera if asked), throttled to the chosen fps and
 * pushed into the bound [FramePipeline].
 *
 * The camera is bound to the source's own lifecycle (RESUMED while started), so it works from
 * any screen. Android closes the camera when VictorCam goes to the background (there is no
 * camera foreground service here); CameraX reopens it when the app is back in front.
 *
 * Needs the CAMERA runtime permission; [start] fails with a clear message without it.
 */
class PhoneCameraFeedSource(
    private val context: Context? = null,
    initialSettings: CameraSettings = CameraSettings()
) : FeedSource {
    override val id: String = FeedSourceKind.PHONE_CAMERA.toDefaultId()
    override val displayName: String = "Phone camera"
    override val description: String =
        "This phone's front or back camera, with resolution, fps, torch and tap-to-focus."

    @Volatile
    var settings: CameraSettings = initialSettings
        private set

    /** Lenses this device has, known after the first [start]. */
    @Volatile
    var availableLenses: Set<CameraLens> = emptySet()
        private set

    @Volatile
    var hasFlash: Boolean = false
        private set

    /** Upright size of the last frame, e.g. "720x1280". */
    @Volatile
    var actualSize: String? = null
        private set

    /** AE fps range in use, if the device reported any. */
    @Volatile
    var actualFpsRange: IntRange? = null
        private set

    @Volatile
    var lastError: String? = null
        private set

    private var pipeline: FramePipeline? = null
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var analysis: ImageAnalysis? = null
    private var executor: ExecutorService? = null
    private val lifecycleOwner by lazy { SourceLifecycleOwner() }
    private val throttle = FrameThrottle(initialSettings.fps)

    @Volatile
    private var active = false

    @Volatile
    private var lastRotation = 0

    @Volatile
    private var lastMirrored = false

    override fun bindPipeline(pipeline: FramePipeline) {
        this.pipeline = pipeline
    }

    override suspend fun start(): Result<Unit> {
        val ctx = context
        if (ctx == null) {
            // JVM unit-test path, like the other sources without a Context.
            active = true
            return Result.success(Unit)
        }
        if (!CameraPermission.isGranted(ctx)) {
            lastError = CameraPermissionLogic.NEEDED_MESSAGE
            return Result.failure(SecurityException(CameraPermissionLogic.NEEDED_MESSAGE))
        }
        val pipe = pipeline ?: return Result.failure(IllegalStateException("Pipeline not bound"))
        return withContext(Dispatchers.Main) {
            runCatching {
                pipe.start()
                bindCamera(ctx, pipe)
                active = true
                lastError = null
            }.onFailure { e ->
                lastError = e.message ?: e.javaClass.simpleName
                unbindQuietly()
            }
        }
    }

    override suspend fun stop() {
        if (context != null) {
            withContext(Dispatchers.Main) { unbindQuietly() }
        }
        active = false
    }

    override fun isActive(): Boolean = active

    override fun statusLine(): String = when {
        lastError != null && !active -> "Camera: ${lastError}"
        active -> buildString {
            append("${settings.lens.label} camera")
            actualSize?.let { append(", ${it}") }
            actualFpsRange?.let { append(", ${it.first}-${it.last} fps") }
            if (settings.torch && hasFlash) append(", torch on")
        }
        else -> "Idle: tap Start (needs camera permission)"
    }

    /**
     * Applies new settings. Lens, resolution and fps re-bind the camera if it is running;
     * torch and mirroring apply live.
     */
    suspend fun applySettings(newSettings: CameraSettings): Result<Unit> {
        val old = settings
        val clean = newSettings.copy(fps = newSettings.fps.coerceIn(CameraSettings.MIN_FPS, CameraSettings.MAX_FPS))
        settings = clean
        val ctx = context
        if (!active || ctx == null) return Result.success(Unit)
        if (clean.needsRebindFrom(old)) {
            val pipe = pipeline ?: return Result.failure(IllegalStateException("Pipeline not bound"))
            return withContext(Dispatchers.Main) {
                runCatching { bindCamera(ctx, pipe) }.onFailure { e ->
                    lastError = e.message
                    settings = old
                    runCatching { bindCamera(ctx, pipe) }
                }
            }
        }
        if (clean.torch != old.torch) setTorchInternal(clean.torch)
        return Result.success(Unit)
    }

    /**
     * Tap-to-focus at a normalised point (0..1) on the upright, possibly mirrored frame this
     * source pushes. Returns false if the camera is not running.
     */
    fun focusAt(x: Float, y: Float): Boolean {
        val cam = camera ?: return false
        val useCase = analysis ?: return false
        val (bx, by) = CameraMath.displayToBuffer(x, y, lastRotation, lastMirrored)
        return runCatching {
            val point = SurfaceOrientedMeteringPointFactory(1f, 1f, useCase).createPoint(bx, by)
            val action = FocusMeteringAction.Builder(
                point,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
            ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
            cam.cameraControl.startFocusAndMetering(action)
            true
        }.getOrDefault(false)
    }

    private fun setTorchInternal(on: Boolean) {
        val cam = camera ?: return
        if (!hasFlash) return
        runCatching { cam.cameraControl.enableTorch(on) }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private suspend fun bindCamera(ctx: Context, pipe: FramePipeline) {
        val prov = provider ?: awaitProvider(ctx).also { provider = it }
        analysis?.let { old ->
            old.clearAnalyzer()
            prov.unbind(old)
        }
        analysis = null
        camera = null

        availableLenses = CameraLens.entries.filter { lens ->
            runCatching { prov.hasCamera(lens.selector()) }.getOrDefault(false)
        }.toSet()
        if (availableLenses.isEmpty()) error("No camera on this device")
        var s = settings
        if (s.lens !in availableLenses) s = s.copy(lens = availableLenses.first())
        settings = s

        val selector = s.lens.selector()
        val info = selector.filter(prov.availableCameraInfos).firstOrNull()
            ?: error("No ${s.lens.label.lowercase()} camera on this device")
        val ranges = runCatching {
            Camera2CameraInfo.from(info)
                .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.map { it.lower..it.upper }
        }.getOrNull().orEmpty()
        val fpsRange = CameraMath.pickFpsRange(s.fps, ranges)
        actualFpsRange = fpsRange

        val builder = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(s.resolution.width, s.resolution.height),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()
            )
        if (fpsRange != null) {
            Camera2Interop.Extender(builder).setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                Range(fpsRange.first, fpsRange.last)
            )
        }
        val useCase = builder.build()
        val exec = executor ?: Executors.newSingleThreadExecutor { r ->
            Thread(r, "VictorCam-PhoneCamera")
        }.also { executor = it }
        throttle.reset(s.fps)
        useCase.setAnalyzer(exec) { proxy -> onFrame(proxy, pipe) }

        lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        val cam = prov.bindToLifecycle(lifecycleOwner, selector, useCase)
        camera = cam
        analysis = useCase
        hasFlash = cam.cameraInfo.hasFlashUnit()
        if (s.torch) setTorchInternal(true)
    }

    private fun onFrame(proxy: ImageProxy, pipe: FramePipeline) {
        proxy.use { image ->
            if (!throttle.shouldEmit(System.nanoTime())) return
            val rotation = image.imageInfo.rotationDegrees
            val mirror = settings.mirrored
            lastRotation = rotation
            lastMirrored = mirror
            val raw = image.toBitmap()
            val upright = uprightBitmap(raw, rotation, mirror)
            actualSize = "${upright.width}x${upright.height}"
            pipe.pushBitmap(upright)
            if (upright !== raw && !upright.isRecycled) upright.recycle()
            if (!raw.isRecycled) raw.recycle()
        }
    }

    private fun unbindQuietly() {
        analysis?.let { useCase ->
            runCatching { useCase.clearAnalyzer() }
            runCatching { provider?.unbind(useCase) }
        }
        analysis = null
        camera = null
        runCatching { lifecycleOwner.moveTo(Lifecycle.State.CREATED) }
        executor?.shutdown()
        executor = null
    }

    private suspend fun awaitProvider(ctx: Context): ProcessCameraProvider =
        suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                try {
                    cont.resume(future.get())
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            }, ContextCompat.getMainExecutor(ctx))
        }

    private class SourceLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).also {
            it.currentState = Lifecycle.State.CREATED
        }
        override val lifecycle: Lifecycle get() = registry
        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }
    }

    companion object {
        internal fun uprightBitmap(src: Bitmap, rotationDegrees: Int, mirror: Boolean): Bitmap {
            val rotation = CameraMath.normalizeRotation(rotationDegrees)
            if (rotation == 0 && !mirror) return src
            val m = Matrix().apply {
                postRotate(rotation.toFloat())
                if (mirror) postScale(-1f, 1f)
            }
            return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        }
    }
}

internal fun CameraLens.selector(): CameraSelector = when (this) {
    CameraLens.BACK -> CameraSelector.DEFAULT_BACK_CAMERA
    CameraLens.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
}
