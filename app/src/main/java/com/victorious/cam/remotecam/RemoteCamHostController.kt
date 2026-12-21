package com.victorious.cam.remotecam

import android.content.Context
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import com.victorious.cam.camera.CameraLens
import com.victorious.cam.camera.CameraPermission
import com.victorious.cam.camera.CameraPermissionLogic
import com.victorious.cam.camera.CameraResolution
import com.victorious.cam.camera.CameraSettings
import com.victorious.cam.camera.PhoneCameraFeedSource
import com.victorious.cam.pipeline.FramePipeline
import com.victorious.cam.streamout.FrameFit
import com.victorious.cam.streamout.StreamOutController
import com.victorious.cam.streamout.StreamOutSettings
import com.victorious.cam.streamout.StreamQuality
import com.victorious.cam.streamout.StreamTargetParser
import com.victorious.cam.streamout.TargetParse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress

/** Live UI state for Phone A (Host) sharing its camera. */
data class RemoteCamHostState(
    val isHosting: Boolean = false,
    val mode: RemoteCamMode = RemoteCamMode.DIRECT,
    val pairingPayload: RemoteCamPairingPayload? = null,
    val pairingUri: String? = null,
    val qrMatrix: RemoteCamQr.Matrix? = null,
    val cameraSettings: CameraSettings = CameraSettings(),
    val clientCount: Int = 0,
    val relayDisplayUrl: String? = null,
    val error: String? = null
)

/**
 * Process-wide owner of Phone A's Remote Camera Host session.
 *
 * Security & consent guarantees:
 * - Hosting ONLY starts on an explicit user action ([startDirect] or [startRelay]).
 * - Generates a fresh per-session cryptographic token held in memory only (never persisted or logged).
 * - Keeps [RemoteCamHostService] running in the foreground with a persistent notification and instant Stop button.
 */
object RemoteCamHostController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(RemoteCamHostState())
    val state: StateFlow<RemoteCamHostState> = _state.asStateFlow()

    val hostPipeline: FramePipeline = FramePipeline(1280, 720)

    private var appContext: Context? = null
    private var cameraSource: PhoneCameraFeedSource? = null
    private var server: RemoteCamHostServer? = null
    private var relayActive: Boolean = false

    @Volatile private var cachedJpeg: ByteArray? = null
    @Volatile private var cachedJpegAtMs: Long = 0L

    val isHosting: Boolean get() = _state.value.isHosting

    /**
     * Starts Direct (Wi-Fi LAN / Victorious Mesh) remote camera hosting on Phone A.
     * Returns null on success or a user-facing error message.
     */
    suspend fun startDirect(
        context: Context,
        hostAddress: String,
        port: Int = RemoteCamPairingPayload.DEFAULT_PORT,
        initialSettings: CameraSettings = _state.value.cameraSettings
    ): String? {
        val ctx = context.applicationContext
        appContext = ctx
        if (!CameraPermission.isGranted(ctx)) {
            val msg = CameraPermissionLogic.NEEDED_MESSAGE
            _state.value = _state.value.copy(error = msg)
            return msg
        }
        val cleanHost = hostAddress.trim()
        if (cleanHost.isEmpty()) {
            val msg = "No Wi-Fi or Victorious Mesh IP address selected"
            _state.value = _state.value.copy(error = msg)
            return msg
        }
        stopInternal(ctx)

        val cam = PhoneCameraFeedSource(ctx, initialSettings).also {
            it.bindPipeline(hostPipeline)
        }
        val camResult = cam.start()
        if (camResult.isFailure) {
            val msg = camResult.exceptionOrNull()?.message ?: "Could not start phone camera"
            _state.value = _state.value.copy(isHosting = false, error = msg)
            return msg
        }
        cameraSource = cam

        val token = RemoteCamPairing.generateSessionToken()
        val srv = RemoteCamHostServer(
            jpegFrame = { encodeHostFrame() },
            statusProvider = { buildHostStatus() },
            commandHandler = { cmd -> handleRemoteCommand(cmd) },
            token = token,
            maxFps = 20,
            maxClients = 2,
            bindAddress = InetAddress.getByName("0.0.0.0"),
            onClientCountChanged = { count ->
                _state.value = _state.value.copy(clientCount = count)
            }
        )
        val boundPort = try {
            srv.start(port)
        } catch (_: IOException) {
            try {
                srv.start(0)
            } catch (e: IOException) {
                cam.stop()
                cameraSource = null
                val msg = "Could not start host server: ${e.message ?: e.javaClass.simpleName}"
                _state.value = _state.value.copy(isHosting = false, error = msg)
                return msg
            }
        }
        server = srv

        val payload = RemoteCamPairingPayload(
            mode = RemoteCamMode.DIRECT,
            host = cleanHost,
            port = boundPort,
            token = token,
            expiresAtEpochMs = System.currentTimeMillis() + RemoteCamPairingPayload.DEFAULT_TTL_MS,
            deviceLabel = Build.MODEL?.take(28)
        )
        val uri = RemoteCamPairing.encodeUri(payload)
        val qr = RemoteCamQr.encode(uri)

        _state.value = RemoteCamHostState(
            isHosting = true,
            mode = RemoteCamMode.DIRECT,
            pairingPayload = payload,
            pairingUri = uri,
            qrMatrix = qr,
            cameraSettings = cam.settings,
            clientCount = 0,
            error = null
        )
        RemoteCamHostService.sync(ctx)
        return null
    }

    /**
     * Starts Relay-mode hosting: pushes Phone A's camera to a user-provided SRT/RTSP/RTMP relay
     * (such as MediaMTX on Victorious's Ubuntu PC) via [StreamOutController] and generates a pairing code
     * carrying [relayPullUrl] for Phone B.
     */
    suspend fun startRelay(
        context: Context,
        relayPushUrl: String,
        relayPullUrl: String,
        initialSettings: CameraSettings = _state.value.cameraSettings
    ): String? {
        val ctx = context.applicationContext
        appContext = ctx
        if (!CameraPermission.isGranted(ctx)) {
            val msg = CameraPermissionLogic.NEEDED_MESSAGE
            _state.value = _state.value.copy(error = msg)
            return msg
        }
        val parsedPush = when (val r = StreamTargetParser.parse(relayPushUrl)) {
            is TargetParse.Error -> {
                _state.value = _state.value.copy(error = r.message)
                return r.message
            }
            is TargetParse.Ok -> r.target
        }
        val pullTrimmed = relayPullUrl.trim().ifEmpty { RemoteCamPairing.deriveRelayPullUrl(relayPushUrl) }
        val pullErr = RemoteCamPairing.validateRelayUrl(pullTrimmed)
        if (pullErr != null) {
            _state.value = _state.value.copy(error = pullErr)
            return pullErr
        }

        stopInternal(ctx)

        val cam = PhoneCameraFeedSource(ctx, initialSettings).also {
            it.bindPipeline(hostPipeline)
        }
        val camResult = cam.start()
        if (camResult.isFailure) {
            val msg = camResult.exceptionOrNull()?.message ?: "Could not start phone camera"
            _state.value = _state.value.copy(isHosting = false, error = msg)
            return msg
        }
        cameraSource = cam

        val quality = when (cam.settings.resolution) {
            CameraResolution.SD_480 -> StreamQuality.SD_480
            CameraResolution.HD_720 -> StreamQuality.HD_720
            CameraResolution.FHD_1080 -> StreamQuality.FHD_1080
        }
        val pushErr = StreamOutController.start(ctx, parsedPush, StreamOutSettings.from(quality))
        if (pushErr != null) {
            cam.stop()
            cameraSource = null
            _state.value = _state.value.copy(isHosting = false, error = pushErr)
            return pushErr
        }
        relayActive = true

        val token = RemoteCamPairing.generateSessionToken()
        val payload = RemoteCamPairingPayload(
            mode = RemoteCamMode.RELAY,
            host = "",
            port = 0,
            token = token,
            relayPullUrl = pullTrimmed,
            expiresAtEpochMs = System.currentTimeMillis() + RemoteCamPairingPayload.DEFAULT_TTL_MS,
            deviceLabel = Build.MODEL?.take(28)
        )
        val uri = RemoteCamPairing.encodeUri(payload)
        val qr = RemoteCamQr.encode(uri)

        _state.value = RemoteCamHostState(
            isHosting = true,
            mode = RemoteCamMode.RELAY,
            pairingPayload = payload,
            pairingUri = uri,
            qrMatrix = qr,
            cameraSettings = cam.settings,
            clientCount = 0,
            relayDisplayUrl = parsedPush.displayUrl,
            error = null
        )
        RemoteCamHostService.sync(ctx)
        return null
    }

    /** Applies local camera settings (lens/torch/resolution/fps) on Phone A while hosting. */
    fun updateLocalSettings(newSettings: CameraSettings) {
        _state.value = _state.value.copy(cameraSettings = newSettings)
        val cam = cameraSource ?: return
        scope.launch {
            cam.applySettings(newSettings)
            _state.value = _state.value.copy(cameraSettings = cam.settings)
        }
    }

    /** Stops hosting immediately, releases camera/network resources, and clears the session token. */
    fun stop(context: Context? = appContext) {
        scope.launch {
            stopInternal(context)
        }
    }

    private suspend fun stopInternal(context: Context?) {
        server?.stop()
        server = null
        if (relayActive) {
            StreamOutController.stop()
            relayActive = false
        }
        cameraSource?.stop()
        cameraSource = null
        hostPipeline.stop()
        cachedJpeg = null
        _state.value = RemoteCamHostState(
            isHosting = false,
            mode = _state.value.mode,
            cameraSettings = _state.value.cameraSettings
        )
        context?.let { RemoteCamHostService.sync(it) }
    }

    @Synchronized
    private fun encodeHostFrame(): ByteArray? {
        val now = SystemClock.elapsedRealtime()
        cachedJpeg?.let { if (now - cachedJpegAtMs < 45L) return it }
        val frame = hostPipeline.latestFrame() ?: return null.also { cachedJpeg = null }
        return try {
            val (w, h) = FrameFit.scaledDown(frame.width, frame.height, 960)
            val scaled = if (w == frame.width && h == frame.height) {
                frame
            } else {
                Bitmap.createScaledBitmap(frame, w, h, true)
            }
            val out = ByteArrayOutputStream(64 * 1024)
            scaled.compress(Bitmap.CompressFormat.JPEG, 72, out)
            if (scaled !== frame) scaled.recycle()
            out.toByteArray().also {
                cachedJpeg = it
                cachedJpegAtMs = now
            }
        } finally {
            frame.recycle()
        }
    }

    private fun handleRemoteCommand(command: RemoteCamCommand): RemoteCamHostStatus {
        val cam = cameraSource ?: return buildHostStatus(ok = false, message = "Host camera not active")
        val current = cam.settings
        val updated = when (command) {
            is RemoteCamCommand.SwitchLens -> {
                val targetLens = command.lens ?: if (current.lens == CameraLens.BACK) CameraLens.FRONT else CameraLens.BACK
                current.copy(lens = targetLens, torch = if (targetLens == CameraLens.FRONT) false else current.torch)
            }
            is RemoteCamCommand.ToggleTorch -> {
                val nextTorch = command.enabled ?: !current.torch
                current.copy(torch = nextTorch)
            }
            is RemoteCamCommand.SetProfile -> {
                current.copy(
                    resolution = command.resolution ?: current.resolution,
                    fps = command.fps?.coerceIn(CameraSettings.MIN_FPS, CameraSettings.MAX_FPS) ?: current.fps
                )
            }
            RemoteCamCommand.Status -> current
        }
        if (updated != current) {
            _state.value = _state.value.copy(cameraSettings = updated)
            scope.launch {
                cam.applySettings(updated)
                _state.value = _state.value.copy(cameraSettings = cam.settings)
            }
        }
        return buildHostStatus(overrideSettings = updated)
    }

    private fun buildHostStatus(
        ok: Boolean = true,
        message: String? = null,
        overrideSettings: CameraSettings? = null
    ): RemoteCamHostStatus {
        val cam = cameraSource
        val s = overrideSettings ?: cam?.settings ?: _state.value.cameraSettings
        return RemoteCamHostStatus(
            ok = ok,
            lens = s.lens,
            torch = s.torch,
            resolution = s.resolution,
            fps = s.fps,
            batteryPct = readBatteryPct(),
            clients = server?.clientCount ?: 0,
            hasFlash = cam?.hasFlash ?: false,
            message = message
        )
    }

    private fun readBatteryPct(): Int {
        val ctx = appContext ?: return -1
        return runCatching {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: -1
        }.getOrDefault(-1)
    }
}
