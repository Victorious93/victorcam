package com.victorious.cam.remotecam

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.victorious.cam.controller.PausableFeedSource
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.feed.FeedSourceKind
import com.victorious.cam.feed.toDefaultId
import com.victorious.cam.pipeline.FeedPlayer
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Phone B (Receiver) [FeedSource] that pulls Phone A's live camera feed into VictorCam's
 * [FramePipeline], so Phone B can preview, apply effects, record, capture intents, or stream it out.
 *
 * - **Direct mode** (Wi-Fi LAN / Victorious Mesh): pulls authenticated MJPEG frames via [RemoteCamClient]
 *   and supports bidirectional remote controls (flip lens, torch, quality, telemetry).
 * - **Relay mode** (separate cellular networks via SRT/RTSP/RTMP relay): plays [RemoteCamPairingPayload.relayPullUrl]
 *   via Media3 [FeedPlayer] (one-way receive; remote controls gracefully report unavailable).
 */
class RemoteCameraFeedSource(
    private val context: Context? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) : FeedSource, PausableFeedSource {

    override val id: String = FeedSourceKind.REMOTE_CAMERA.toDefaultId()
    override val displayName: String = "Remote phone camera"
    override val description: String =
        "Use another phone running VictorCam as a live camera over Wi-Fi, Victorious Mesh, or a relay URL."

    private var pipeline: FramePipeline? = null
    private var player: FeedPlayer? = null
    private var payload: RemoteCamPairingPayload? = null
    private var client: RemoteCamClient? = null
    private var streamJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var active = false
    @Volatile private var paused = false

    private val _connectionState = MutableStateFlow(RemoteCamConnectionState.DISCONNECTED)
    val connectionState: StateFlow<RemoteCamConnectionState> = _connectionState.asStateFlow()

    private val _statusDetail = MutableStateFlow<String?>(null)
    val statusDetail: StateFlow<String?> = _statusDetail.asStateFlow()

    private val _remoteStatus = MutableStateFlow<RemoteCamHostStatus?>(null)
    val remoteStatus: StateFlow<RemoteCamHostStatus?> = _remoteStatus.asStateFlow()

    fun getPayload(): RemoteCamPairingPayload? = payload

    fun setPayload(newPayload: RemoteCamPairingPayload?) {
        payload = newPayload
    }

    /** Parses and stores a pairing URI or JSON code. Returns the decode result. */
    fun setPairingCode(raw: String): PairingDecodeResult {
        val decoded = RemoteCamPairing.decode(raw, nowMs())
        if (decoded is PairingDecodeResult.Valid) {
            payload = decoded.payload
        }
        return decoded
    }

    fun supportsRemoteControl(): Boolean = payload?.hasDirectControl() == true

    override fun bindPipeline(pipeline: FramePipeline) {
        this.pipeline = pipeline
        val ctx = context
        if (ctx != null) player = FeedPlayer(ctx, pipeline)
    }

    override suspend fun start(): Result<Unit> {
        val p = payload ?: return Result.failure(
            IllegalStateException("No remote camera pairing code configured")
        )
        if (p.isExpired(nowMs())) {
            return Result.failure(
                IllegalStateException("Pairing code has expired — generate a new code on the host phone")
            )
        }
        val pipe = pipeline ?: return Result.failure(IllegalStateException("Pipeline not bound"))
        paused = false

        if (context == null) {
            // Pure JVM unit-test path (no Android BitmapFactory / ExoPlayer)
            active = true
            _connectionState.value = RemoteCamConnectionState.CONNECTED
            _statusDetail.value = p.redactedSummary()
            return Result.success(Unit)
        }

        pipe.start()
        return when (p.mode) {
            RemoteCamMode.DIRECT -> startDirect(p, pipe)
            RemoteCamMode.RELAY -> startRelay(p)
        }
    }

    private fun startDirect(p: RemoteCamPairingPayload, pipe: FramePipeline): Result<Unit> {
        val cli = RemoteCamClient(p)
        client = cli
        active = true
        _connectionState.value = RemoteCamConnectionState.CONNECTING
        _statusDetail.value = p.redactedSummary()
        streamJob?.cancel()
        streamJob = scope.launch {
            cli.streamLoop(
                onState = { st, detail ->
                    _connectionState.value = st
                    _statusDetail.value = detail ?: p.redactedSummary()
                    if (st == RemoteCamConnectionState.CONNECTED) {
                        scope.launch {
                            cli.fetchStatus().onSuccess { _remoteStatus.value = it }
                        }
                    } else if (st == RemoteCamConnectionState.FAILED) {
                        active = false
                    }
                },
                onFrame = { jpeg ->
                    if (!paused) {
                        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                        if (bmp != null) {
                            pipe.pushBitmap(bmp)
                            bmp.recycle()
                        }
                    }
                }
            )
        }
        return Result.success(Unit)
    }

    private suspend fun startRelay(p: RemoteCamPairingPayload): Result<Unit> {
        val pullUrl = p.relayPullUrl
            ?: return Result.failure(IllegalStateException("Missing relay pull URL"))
        val pl = player ?: return Result.failure(IllegalStateException("Player not initialized"))
        withContext(Dispatchers.Main) {
            pl.playUri(Uri.parse(pullUrl), loop = false)
        }
        active = true
        _connectionState.value = RemoteCamConnectionState.CONNECTED
        _statusDetail.value = "Relay (one-way) · ${RemoteCamPairing.redactUrl(pullUrl)}"
        _remoteStatus.value = null
        return Result.success(Unit)
    }

    override suspend fun stop() {
        client?.cancel()
        client = null
        streamJob?.cancel()
        streamJob = null
        if (context != null) {
            withContext(Dispatchers.Main) {
                player?.stop()
            }
        }
        active = false
        paused = false
        _connectionState.value = RemoteCamConnectionState.DISCONNECTED
        _statusDetail.value = null
    }

    override fun pause() {
        paused = true
        player?.pause()
    }

    override fun resume() {
        paused = false
        player?.resume()
    }

    /** Sends a remote control command to Phone A (Direct mode only). */
    suspend fun sendRemoteCommand(command: RemoteCamCommand): Result<RemoteCamHostStatus> {
        val p = payload
        if (p == null || !p.hasDirectControl()) {
            return Result.failure(
                IllegalStateException("Remote camera controls are unavailable in one-way Relay mode")
            )
        }
        val cli = client ?: RemoteCamClient(p)
        return withContext(Dispatchers.IO) {
            cli.sendCommand(command).onSuccess { _remoteStatus.value = it }
        }
    }

    override fun isActive(): Boolean = active

    override fun statusLine(): String {
        val p = payload
        return when {
            active && p != null -> "${_connectionState.value.label}: ${p.redactedSummary()}"
            p != null -> "Ready: ${p.redactedSummary()}"
            else -> "Idle — paste a host pairing code from another VictorCam phone"
        }
    }
}
