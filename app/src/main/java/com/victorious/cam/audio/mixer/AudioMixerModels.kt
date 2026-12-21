package com.victorious.cam.audio.mixer

/** Channels managed by the VictorCam multi-channel PCM audio mixer. */
enum class MixerChannelId {
    MICROPHONE,
    CLIP_AUDIO,
    TEST_TONE
}

/** Optional reference signal / ambience generator for A/V sync and level checks. */
enum class TestToneMode(val frequencyHz: Double) {
    SILENCE(0.0),
    TONE_440HZ(440.0),
    TONE_1KHZ(1000.0)
}

/** Supported PCM sample rates aligned with AAC capture and RootEncoder stream-out. */
enum class AudioSampleRate(val hz: Int) {
    HZ_44100(44_100),
    HZ_48000(48_000)
}

/** Gain, mute/solo, and optional noise gate settings for one mixer channel. */
data class ChannelState(
    val gain: Float = 1.0f,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val noiseGateEnabled: Boolean = false,
    val noiseGateThresholdDb: Float = DEFAULT_NOISE_GATE_DB
) {
    fun clamped(): ChannelState = copy(
        gain = gain.coerceIn(MIN_GAIN, MAX_GAIN),
        noiseGateThresholdDb = noiseGateThresholdDb.coerceIn(MIN_NOISE_GATE_DB, MAX_NOISE_GATE_DB)
    )

    companion object {
        const val MIN_GAIN = 0.0f
        const val MAX_GAIN = 2.0f
        const val MIN_NOISE_GATE_DB = -80f
        const val MAX_NOISE_GATE_DB = -10f
        const val DEFAULT_NOISE_GATE_DB = -45f
    }
}

/** Output routing switches for the mixed master bus. */
data class AudioRouting(
    val toLiveCapture: Boolean = true,
    val toStreamOut: Boolean = true,
    val toLocalMonitor: Boolean = false
)

/** Full mixer configuration and runtime mic-permission flag. Pure and JVM-testable. */
data class AudioMixerState(
    val sampleRate: AudioSampleRate = AudioSampleRate.HZ_44100,
    val stereo: Boolean = true,
    val microphone: ChannelState = ChannelState(
        gain = 1.0f,
        muted = false,
        solo = false,
        noiseGateEnabled = true,
        noiseGateThresholdDb = ChannelState.DEFAULT_NOISE_GATE_DB
    ),
    val clipAudio: ChannelState = ChannelState(
        gain = 1.0f,
        muted = false,
        solo = false
    ),
    val testTone: ChannelState = ChannelState(
        gain = 0.25f,
        muted = true,
        solo = false
    ),
    val testToneMode: TestToneMode = TestToneMode.TONE_1KHZ,
    val masterGain: Float = 1.0f,
    val masterMuted: Boolean = false,
    val routing: AudioRouting = AudioRouting(),
    val micPermissionGranted: Boolean = false
) {
    val channelCount: Int get() = if (stereo) 2 else 1

    fun channel(id: MixerChannelId): ChannelState = when (id) {
        MixerChannelId.MICROPHONE -> microphone
        MixerChannelId.CLIP_AUDIO -> clipAudio
        MixerChannelId.TEST_TONE -> testTone
    }

    fun withChannel(id: MixerChannelId, state: ChannelState): AudioMixerState {
        val c = state.clamped()
        return when (id) {
            MixerChannelId.MICROPHONE -> copy(microphone = c)
            MixerChannelId.CLIP_AUDIO -> copy(clipAudio = c)
            MixerChannelId.TEST_TONE -> copy(testTone = c)
        }
    }

    fun anySolo(): Boolean = microphone.solo || clipAudio.solo || testTone.solo

    /**
     * Whether [id] contributes audio to the master bus given mute, solo, master mute,
     * and runtime microphone permission state.
     */
    fun isChannelAudible(id: MixerChannelId): Boolean {
        if (masterMuted) return false
        if (id == MixerChannelId.MICROPHONE && !micPermissionGranted) return false
        val ch = channel(id)
        if (ch.muted) return false
        if (anySolo() && !ch.solo) return false
        return ch.gain > 0f && masterGain > 0f
    }

    fun clamped(): AudioMixerState = copy(
        microphone = microphone.clamped(),
        clipAudio = clipAudio.clamped(),
        testTone = testTone.clamped(),
        masterGain = masterGain.coerceIn(ChannelState.MIN_GAIN, ChannelState.MAX_GAIN)
    )
}

/** Peak and RMS level reading in dBFS ([-96, 0]) plus near-full-scale clipping flag. */
data class MeterLevel(
    val peakDbfs: Float = MIN_DBFS,
    val rmsDbfs: Float = MIN_DBFS,
    val clipping: Boolean = false
) {
    companion object {
        const val MIN_DBFS = -96f
        val SILENT = MeterLevel()
    }
}

/** Per-channel and master bus meters produced by each mixed PCM block. */
data class MixerMeters(
    val microphone: MeterLevel = MeterLevel.SILENT,
    val clipAudio: MeterLevel = MeterLevel.SILENT,
    val testTone: MeterLevel = MeterLevel.SILENT,
    val master: MeterLevel = MeterLevel.SILENT
) {
    fun forChannel(id: MixerChannelId): MeterLevel = when (id) {
        MixerChannelId.MICROPHONE -> microphone
        MixerChannelId.CLIP_AUDIO -> clipAudio
        MixerChannelId.TEST_TONE -> testTone
    }

    companion object {
        val SILENT = MixerMeters()
    }
}

/**
 * Pure key/value serialization for [AudioMixerState] under the `audio_mixer` preset namespace.
 * Runtime-only fields like `micPermissionGranted` are intentionally excluded.
 */
object AudioMixerCodec {
    const val NAMESPACE = "audio_mixer"

    const val KEY_SAMPLE_RATE = "$NAMESPACE.sample_rate"
    const val KEY_STEREO = "$NAMESPACE.stereo"
    const val KEY_MIC_GAIN = "$NAMESPACE.mic.gain"
    const val KEY_MIC_MUTED = "$NAMESPACE.mic.muted"
    const val KEY_MIC_SOLO = "$NAMESPACE.mic.solo"
    const val KEY_MIC_GATE_ENABLED = "$NAMESPACE.mic.gate.enabled"
    const val KEY_MIC_GATE_DB = "$NAMESPACE.mic.gate.db"
    const val KEY_CLIP_GAIN = "$NAMESPACE.clip.gain"
    const val KEY_CLIP_MUTED = "$NAMESPACE.clip.muted"
    const val KEY_CLIP_SOLO = "$NAMESPACE.clip.solo"
    const val KEY_TONE_GAIN = "$NAMESPACE.tone.gain"
    const val KEY_TONE_MUTED = "$NAMESPACE.tone.muted"
    const val KEY_TONE_SOLO = "$NAMESPACE.tone.solo"
    const val KEY_TONE_MODE = "$NAMESPACE.tone.mode"
    const val KEY_MASTER_GAIN = "$NAMESPACE.master.gain"
    const val KEY_MASTER_MUTED = "$NAMESPACE.master.muted"
    const val KEY_ROUTE_CAPTURE = "$NAMESPACE.route.capture"
    const val KEY_ROUTE_STREAM = "$NAMESPACE.route.stream"
    const val KEY_ROUTE_MONITOR = "$NAMESPACE.route.monitor"

    fun encode(state: AudioMixerState): Map<String, String> {
        val s = state.clamped()
        return linkedMapOf(
            KEY_SAMPLE_RATE to s.sampleRate.name,
            KEY_STEREO to s.stereo.toString(),
            KEY_MIC_GAIN to s.microphone.gain.toString(),
            KEY_MIC_MUTED to s.microphone.muted.toString(),
            KEY_MIC_SOLO to s.microphone.solo.toString(),
            KEY_MIC_GATE_ENABLED to s.microphone.noiseGateEnabled.toString(),
            KEY_MIC_GATE_DB to s.microphone.noiseGateThresholdDb.toString(),
            KEY_CLIP_GAIN to s.clipAudio.gain.toString(),
            KEY_CLIP_MUTED to s.clipAudio.muted.toString(),
            KEY_CLIP_SOLO to s.clipAudio.solo.toString(),
            KEY_TONE_GAIN to s.testTone.gain.toString(),
            KEY_TONE_MUTED to s.testTone.muted.toString(),
            KEY_TONE_SOLO to s.testTone.solo.toString(),
            KEY_TONE_MODE to s.testToneMode.name,
            KEY_MASTER_GAIN to s.masterGain.toString(),
            KEY_MASTER_MUTED to s.masterMuted.toString(),
            KEY_ROUTE_CAPTURE to s.routing.toLiveCapture.toString(),
            KEY_ROUTE_STREAM to s.routing.toStreamOut.toString(),
            KEY_ROUTE_MONITOR to s.routing.toLocalMonitor.toString()
        )
    }

    fun decode(
        values: Map<String, String>,
        fallback: AudioMixerState = AudioMixerState()
    ): AudioMixerState {
        fun float(key: String, def: Float): Float = values[key]?.toFloatOrNull() ?: def
        fun bool(key: String, def: Boolean): Boolean = values[key]?.toBooleanStrictOrNull() ?: def

        val sampleRate = values[KEY_SAMPLE_RATE]?.let { name ->
            AudioSampleRate.entries.firstOrNull { it.name == name }
        } ?: fallback.sampleRate

        val toneMode = values[KEY_TONE_MODE]?.let { name ->
            TestToneMode.entries.firstOrNull { it.name == name }
        } ?: fallback.testToneMode

        return fallback.copy(
            sampleRate = sampleRate,
            stereo = bool(KEY_STEREO, fallback.stereo),
            microphone = fallback.microphone.copy(
                gain = float(KEY_MIC_GAIN, fallback.microphone.gain),
                muted = bool(KEY_MIC_MUTED, fallback.microphone.muted),
                solo = bool(KEY_MIC_SOLO, fallback.microphone.solo),
                noiseGateEnabled = bool(KEY_MIC_GATE_ENABLED, fallback.microphone.noiseGateEnabled),
                noiseGateThresholdDb = float(KEY_MIC_GATE_DB, fallback.microphone.noiseGateThresholdDb)
            ),
            clipAudio = fallback.clipAudio.copy(
                gain = float(KEY_CLIP_GAIN, fallback.clipAudio.gain),
                muted = bool(KEY_CLIP_MUTED, fallback.clipAudio.muted),
                solo = bool(KEY_CLIP_SOLO, fallback.clipAudio.solo)
            ),
            testTone = fallback.testTone.copy(
                gain = float(KEY_TONE_GAIN, fallback.testTone.gain),
                muted = bool(KEY_TONE_MUTED, fallback.testTone.muted),
                solo = bool(KEY_TONE_SOLO, fallback.testTone.solo)
            ),
            testToneMode = toneMode,
            masterGain = float(KEY_MASTER_GAIN, fallback.masterGain),
            masterMuted = bool(KEY_MASTER_MUTED, fallback.masterMuted),
            routing = AudioRouting(
                toLiveCapture = bool(KEY_ROUTE_CAPTURE, fallback.routing.toLiveCapture),
                toStreamOut = bool(KEY_ROUTE_STREAM, fallback.routing.toStreamOut),
                toLocalMonitor = bool(KEY_ROUTE_MONITOR, fallback.routing.toLocalMonitor)
            )
        ).clamped()
    }
}
