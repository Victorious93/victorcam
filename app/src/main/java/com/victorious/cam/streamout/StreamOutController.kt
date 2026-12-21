package com.victorious.cam.streamout

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.library.generic.GenericStream
import com.pedro.srt.srt.packets.control.handshake.EncryptionType
import com.victorious.cam.audio.mixer.AudioMixerController
import com.victorious.cam.audio.mixer.MixerAudioSource
import com.victorious.cam.streamout.preview.LanAddress
import com.victorious.cam.streamout.preview.MjpegPreviewServer
import com.victorious.cam.streamout.preview.MjpegProtocol
import com.victorious.cam.streamout.preview.PreviewUrls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress

/** State of the optional local MJPEG preview. */
data class LocalPreviewState(val running: Boolean = false, val urls: PreviewUrls? = null, val error: String? = null)

/**
 * Process-wide owner of the stream-out session (RootEncoder [GenericStream]) and the local MJPEG
 * preview. All public calls are made on the main thread; encoder callbacks are posted back to it.
 * Transitions come from the pure [StreamSession]; this class only carries out the effects.
 */
object StreamOutController {
    private val main = Handler(Looper.getMainLooper())
    private val session = StreamSession(nowMs = { SystemClock.elapsedRealtime() })

    private val _state = MutableStateFlow<StreamOutState>(StreamOutState.Idle)
    val state: StateFlow<StreamOutState> = _state.asStateFlow()

    private val _preview = MutableStateFlow(LocalPreviewState())
    val preview: StateFlow<LocalPreviewState> = _preview.asStateFlow()

    private var appContext: Context? = null
    private var stream: GenericStream? = null
    private var target: StreamTarget? = null
    private var settings: StreamOutSettings = StreamOutSettings()
    private var previewServer: MjpegPreviewServer? = null
    private val retryRunnable = Runnable { dispatch(StreamEvent.RetryDue) }

    val usesMicrophone: Boolean get() = _state.value.isActive && (settings.audio == StreamAudio.MICROPHONE || (settings.audio == StreamAudio.MIXER && AudioMixerController.isAnyMicActive()))

    private val checker = object : ConnectChecker {
        override fun onConnectionStarted(url: String) {}
        override fun onConnectionSuccess() = post(StreamEvent.Connected)
        override fun onConnectionFailed(reason: String) = post(StreamEvent.ConnectionFailed(reason))
        override fun onDisconnect() = post(StreamEvent.Disconnected)
        override fun onAuthError() = post(StreamEvent.AuthError)
        override fun onAuthSuccess() {}
        override fun onNewBitrate(bitrate: Long) = post(StreamEvent.Bitrate(bitrate))
    }

    private fun post(event: StreamEvent) {
        main.post { dispatch(event) }
    }

    /** Starts pushing the live feed. Returns an error message, or null when connecting began. */
    fun start(context: Context, target: StreamTarget, settings: StreamOutSettings): String? {
        if (_state.value.isActive) return "Already streaming. Stop first."
        val ctx = context.applicationContext
        appContext = ctx
        this.target = target
        val st = settings.validated()
        this.settings = st
        val audio: AudioSource = when (st.audio) {
            StreamAudio.MICROPHONE -> MicrophoneSource()
            StreamAudio.MIXER -> MixerAudioSource(ctx)
            StreamAudio.NONE -> NoAudioSource()
        }
        val s = try {
            GenericStream(ctx, checker, LiveFeedVideoSource(), audio)
        } catch (e: Exception) {
            return "Could not create the encoder: " + (e.message ?: e.javaClass.simpleName)
        }
        stream = s
        val client = s.getStreamClient()
        client.setReTries(0) // reconnects are driven by StreamSession
        client.setOnlyVideo(st.audio == StreamAudio.NONE)
        val user = target.user
        if (user != null) client.setAuthorization(user, target.password ?: "")
        val passphrase = target.srtPassphrase
        if (target.protocol == StreamProtocol.SRT && passphrase != null) {
            client.setPassphrase(passphrase, encryptionFor(target.srtKeyLength))
        }
        s.forceFpsLimit(true)
        if (!prepare(s)) {
            releaseStream()
            return "This phone's encoder rejected " + st.width + "x" + st.height + " at " + st.fps + " fps. Try a lower quality."
        }
        dispatch(StreamEvent.Start(target.displayUrl, st.autoReconnect))
        StreamOutService.sync(ctx)
        return null
    }

    fun stop() {
        dispatch(StreamEvent.Stop)
    }

    /** Starts the local MJPEG preview on [port]. Returns an error message or null. */
    fun startPreview(context: Context, port: Int = MjpegPreviewServer.DEFAULT_PORT): String? {
        if (previewServer?.isRunning == true) return null
        val host = LanAddress.current()
        if (host == null) {
            val message = "No private Wi-Fi, Ethernet or USB tether address found"
            _preview.value = LocalPreviewState(error = message)
            return message
        }
        appContext = context.applicationContext
        val jpeg = LiveFeedJpeg()
        val server = MjpegPreviewServer(jpegFrame = { jpeg.current() }, bindAddress = InetAddress.getByName(host))
        return try {
            val bound = server.start(port)
            previewServer = server
            _preview.value = LocalPreviewState(
                running = true,
                urls = MjpegProtocol.urls(host, bound, server.token)
            )
            StreamOutService.sync(context.applicationContext)
            null
        } catch (_: Exception) {
            server.stop()
            previewServer = null
            val message = "Could not start local preview on the selected private interface"
            _preview.value = LocalPreviewState(error = message)
            message
        }
    }

    fun stopPreview() {
        previewServer?.stop()
        previewServer = null
        _preview.value = LocalPreviewState()
        appContext?.let { StreamOutService.sync(it) }
    }

    /** Stops streaming and the preview (notification "Stop" action). */
    fun stopAll() {
        stop()
        stopPreview()
    }

    val anythingRunning: Boolean get() = _state.value.isActive || previewServer?.isRunning == true

    private fun dispatch(event: StreamEvent) {
        val effect = session.on(event)
        _state.value = session.state
        when (effect) {
            StreamEffect.None -> Unit
            StreamEffect.Connect -> connect()
            is StreamEffect.ScheduleRetry -> {
                stream?.let { if (it.isStreaming) it.stopStream() }
                main.removeCallbacks(retryRunnable)
                main.postDelayed(retryRunnable, effect.delayMs)
            }
            StreamEffect.Teardown -> {
                main.removeCallbacks(retryRunnable)
                releaseStream()
                appContext?.let { StreamOutService.sync(it) }
            }
        }
    }

    private fun connect() {
        val s = stream ?: return
        val t = target ?: return
        try {
            if (s.isStreaming) s.stopStream()
            if (!prepare(s)) {
                post(StreamEvent.ConnectionFailed("Encoder could not restart"))
                return
            }
            s.startStream(t.encoderUrl)
        } catch (e: Exception) {
            post(StreamEvent.ConnectionFailed(e.message ?: "Could not start the stream"))
        }
    }

    private fun prepare(s: GenericStream): Boolean = try {
        val st = settings
        s.prepareVideo(st.width, st.height, st.videoBitrateBps, st.fps, st.keyframeIntervalSec, 0) &&
            s.prepareAudio(st.audioSampleRate, true, st.audioBitrateBps, true, true)
    } catch (_: Exception) {
        false
    }

    private fun releaseStream() {
        val s = stream ?: return
        stream = null
        try { if (s.isStreaming) s.stopStream() } catch (_: Exception) { }
        try { s.release() } catch (_: Exception) { }
    }

    private fun encryptionFor(len: SrtKeyLength?): EncryptionType = when (len) {
        SrtKeyLength.AES192 -> EncryptionType.AES192
        SrtKeyLength.AES256 -> EncryptionType.AES256
        else -> EncryptionType.AES128
    }
}
