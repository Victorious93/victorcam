package com.victorious.cam.audio.mixer

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.victorious.cam.controller.PresetSettingsProvider
import com.victorious.cam.controller.PresetSettingsRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Listener that receives mixed 16-bit PCM blocks from [AudioMixerController]. */
fun interface MixedPcmConsumer {
    fun onMixedPcm(
        pcm: ShortArray,
        sampleRateHz: Int,
        stereo: Boolean,
        timestampUs: Long
    )
}

/**
 * App-wide owner of the multi-channel Audio Mixer:
 * - Persists settings in SharedPreferences and registers with [PresetSettingsRegistry]
 * - Runs a lightweight PCM pump thread when live monitoring, capture, or stream-out is active
 * - Gracefully mutes the microphone channel if RECORD_AUDIO permission is denied while keeping
 *   Clip Audio and Test Tone channels operational
 */
class AudioMixerController private constructor(private val appContext: Context) {
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load().copy(micPermissionGranted = checkMicPermission()))
    val state: StateFlow<AudioMixerState> = _state.asStateFlow()

    private val _meters = MutableStateFlow(MixerMeters.SILENT)
    val meters: StateFlow<MixerMeters> = _meters.asStateFlow()

    private val _running = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _running.asStateFlow()

    private val consumers = CopyOnWriteArrayList<MixedPcmConsumer>()
    private val clipQueue = ConcurrentLinkedQueue<ShortArray>()
    private val pumpActive = AtomicBoolean(false)
    private var pumpThread: Thread? = null
    private val toneGenerator = TestToneGenerator()

    private val presetProvider = object : PresetSettingsProvider {
        override val namespace: String = AudioMixerCodec.NAMESPACE
        override fun capture(): Map<String, String> = AudioMixerCodec.encode(_state.value)
        override suspend fun restore(values: Map<String, String>) {
            val restored = AudioMixerCodec.decode(values, fallback = _state.value)
            update(restored)
        }
    }

    init {
        registerPresetProvider()
    }

    fun registerPresetProvider() {
        PresetSettingsRegistry.register(presetProvider)
    }

    fun refreshMicPermission(): Boolean {
        val granted = checkMicPermission()
        if (_state.value.micPermissionGranted != granted) {
            _state.value = _state.value.copy(micPermissionGranted = granted)
        }
        return granted
    }

    fun update(newState: AudioMixerState) {
        val clamped = newState.clamped().copy(micPermissionGranted = checkMicPermission())
        _state.value = clamped
        persist(clamped)
    }

    fun updateChannel(id: MixerChannelId, transform: (ChannelState) -> ChannelState) {
        val cur = _state.value
        update(cur.withChannel(id, transform(cur.channel(id))))
    }

    fun updateRouting(transform: (AudioRouting) -> AudioRouting) {
        val cur = _state.value
        update(cur.copy(routing = transform(cur.routing)))
    }

    fun resetDefaults() {
        update(AudioMixerState(micPermissionGranted = checkMicPermission()))
    }

    /** Queues decoded 16-bit PCM samples from the active clip/media source for mixing. */
    fun submitClipPcm(samples: ShortArray) {
        if (samples.isEmpty()) return
        while (clipQueue.size >= MAX_CLIP_QUEUE_BLOCKS) {
            clipQueue.poll()
        }
        clipQueue.offer(samples)
    }

    fun clearClipQueue() {
        clipQueue.clear()
    }

    fun addConsumer(consumer: MixedPcmConsumer) {
        consumers.addIfAbsent(consumer)
        ensureRunning()
    }

    fun removeConsumer(consumer: MixedPcmConsumer) {
        consumers.remove(consumer)
    }

    /** Whether the mixer is currently using the device microphone (for foreground service type). */
    fun isMicActive(): Boolean {
        val s = _state.value
        return s.micPermissionGranted && !s.microphone.muted
    }

    fun startEngine() {
        ensureRunning()
    }

    fun stopEngine() {
        if (!pumpActive.compareAndSet(true, false)) return
        pumpThread?.interrupt()
        try {
            pumpThread?.join(500)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        pumpThread = null
        _running.value = false
        _meters.value = MixerMeters.SILENT
    }

    private fun ensureRunning() {
        if (!pumpActive.compareAndSet(false, true)) return
        _running.value = true
        toneGenerator.reset()
        val t = Thread({ runPumpLoop() }, "VictorCam-AudioMixer").apply {
            isDaemon = true
        }
        pumpThread = t
        t.start()
    }

    private fun runPumpLoop() {
        var recorder: AudioRecord? = null
        var monitorTrack: AudioTrack? = null
        var activeSampleRate = _state.value.sampleRate.hz
        var activeStereo = _state.value.stereo

        try {
            while (pumpActive.get()) {
                val s = _state.value
                val sampleRate = s.sampleRate.hz
                val stereo = s.stereo
                val channels = if (stereo) 2 else 1
                val frameCount = (sampleRate * BLOCK_DURATION_MS) / 1000
                val sampleCount = frameCount * channels

                if (sampleRate != activeSampleRate || stereo != activeStereo) {
                    releaseRecorder(recorder); recorder = null
                    releaseTrack(monitorTrack); monitorTrack = null
                    activeSampleRate = sampleRate
                    activeStereo = stereo
                }

                // Manage AudioRecord lifecycle based on permission + mute
                val wantMic = s.micPermissionGranted && !s.microphone.muted
                if (wantMic && recorder == null) {
                    recorder = openMicRecorder(sampleRate, stereo)
                } else if (!wantMic && recorder != null) {
                    releaseRecorder(recorder)
                    recorder = null
                }

                // Manage local monitor AudioTrack lifecycle
                val wantMonitor = s.routing.toLocalMonitor && !s.masterMuted
                if (wantMonitor && monitorTrack == null) {
                    monitorTrack = openMonitorTrack(sampleRate, stereo)
                } else if (!wantMonitor && monitorTrack != null) {
                    releaseTrack(monitorTrack)
                    monitorTrack = null
                }

                val blockStartMs = SystemClock.elapsedRealtime()

                // Read mic block if active, otherwise pace with wall clock
                val micPcm = if (recorder != null) {
                    val buf = ShortArray(sampleCount)
                    val read = try {
                        recorder.read(buf, 0, sampleCount)
                    } catch (_: SecurityException) {
                        releaseRecorder(recorder)
                        recorder = null
                        _state.value = _state.value.copy(micPermissionGranted = false)
                        0
                    } catch (_: Exception) {
                        0
                    }
                    if (read > 0) buf else null
                } else {
                    null
                }

                val clipPcm = clipQueue.poll()
                val result = AudioMixerEngine.mixBlock(
                    state = s,
                    micPcm = micPcm,
                    clipPcm = clipPcm,
                    frameCount = frameCount,
                    toneGenerator = toneGenerator
                )
                _meters.value = result.meters

                if (monitorTrack != null && s.routing.toLocalMonitor) {
                    try {
                        monitorTrack.write(result.mixedPcm, 0, result.mixedPcm.size)
                    } catch (_: Exception) {
                        releaseTrack(monitorTrack)
                        monitorTrack = null
                    }
                }

                val timestampUs = System.nanoTime() / 1000L
                for (consumer in consumers) {
                    try {
                        consumer.onMixedPcm(result.mixedPcm, sampleRate, stereo, timestampUs)
                    } catch (_: Exception) {
                        // Isolate consumer errors so the mixer pump stays healthy
                    }
                }

                // If no blocking AudioRecord read paced this loop, sleep the remainder of the block
                if (recorder == null) {
                    val elapsed = SystemClock.elapsedRealtime() - blockStartMs
                    val remaining = BLOCK_DURATION_MS - elapsed
                    if (remaining > 0L) {
                        try {
                            Thread.sleep(remaining)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }
            }
        } finally {
            releaseRecorder(recorder)
            releaseTrack(monitorTrack)
            pumpActive.set(false)
            _running.value = false
            _meters.value = MixerMeters.SILENT
        }
    }

    @SuppressLint("MissingPermission")
    private fun openMicRecorder(sampleRate: Int, stereo: Boolean): AudioRecord? {
        if (!checkMicPermission()) return null
        val channelConfig = if (stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        return try {
            val rec = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(channelConfig)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .build()
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                rec.startRecording()
                rec
            } else {
                rec.release()
                null
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun openMonitorTrack(sampleRate: Int, stereo: Boolean): AudioTrack? {
        val channelMask = if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        return try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also { it.play() }
        } catch (_: Exception) {
            null
        }
    }

    private fun releaseRecorder(rec: AudioRecord?) {
        if (rec == null) return
        try { rec.stop() } catch (_: Exception) { }
        try { rec.release() } catch (_: Exception) { }
    }

    private fun releaseTrack(track: AudioTrack?) {
        if (track == null) return
        try { track.stop() } catch (_: Exception) { }
        try { track.release() } catch (_: Exception) { }
    }

    private fun checkMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun persist(state: AudioMixerState) {
        val editor = prefs.edit().clear()
        AudioMixerCodec.encode(state).forEach { (k, v) -> editor.putString(k, v) }
        editor.apply()
    }

    private fun load(): AudioMixerState {
        val map = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        return AudioMixerCodec.decode(map)
    }

    companion object {
        const val PREFS_NAME = "victorcam_audio_mixer"
        private const val BLOCK_DURATION_MS = 20
        private const val MAX_CLIP_QUEUE_BLOCKS = 32

        @Volatile
        private var instance: AudioMixerController? = null

        fun get(context: Context): AudioMixerController =
            instance ?: synchronized(this) {
                instance ?: AudioMixerController(context.applicationContext).also { instance = it }
            }

        /** Quick check without creating an instance; used by foreground-service sync. */
        fun isAnyMicActive(): Boolean = instance?.isMicActive() == true
    }
}
