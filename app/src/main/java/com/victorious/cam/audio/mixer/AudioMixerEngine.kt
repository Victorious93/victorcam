package com.victorious.cam.audio.mixer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Result of mixing a single block of 16-bit PCM frames. */
data class MixResult(
    val mixedPcm: ShortArray,
    val meters: MixerMeters
)

/**
 * Phase-continuous reference tone / silence generator for A/V sync and level checks.
 * Produces 16-bit signed PCM frames at 44.1 kHz or 48 kHz, mono or interleaved stereo.
 */
class TestToneGenerator(
    private val amplitude: Double = DEFAULT_AMPLITUDE
) {
    private var phaseRadians: Double = 0.0

    fun reset() {
        phaseRadians = 0.0
    }

    fun generate(
        mode: TestToneMode,
        sampleRateHz: Int,
        stereo: Boolean,
        frameCount: Int
    ): ShortArray {
        val channels = if (stereo) 2 else 1
        val out = ShortArray((frameCount.coerceAtLeast(0)) * channels)
        if (frameCount <= 0 || mode == TestToneMode.SILENCE || sampleRateHz <= 0) {
            return out
        }
        val twoPi = 2.0 * PI
        val phaseStep = twoPi * mode.frequencyHz / sampleRateHz.toDouble()
        val peak = (amplitude.coerceIn(0.0, 1.0)) * Short.MAX_VALUE.toDouble()
        var phase = phaseRadians
        var idx = 0
        for (f in 0 until frameCount) {
            val sample = (sin(phase) * peak).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            out[idx++] = sample
            if (stereo) {
                out[idx++] = sample
            }
            phase += phaseStep
            if (phase >= twoPi) {
                phase -= twoPi
            }
        }
        phaseRadians = phase
        return out
    }

    companion object {
        /** -6 dBFS reference sine amplitude so 100% tone gain leaves safe headroom. */
        const val DEFAULT_AMPLITUDE = 0.5
    }
}

/**
 * Pure Kotlin 16-bit PCM audio mixing engine.
 *
 * Supports multi-channel summing (Microphone, Clip/Media Audio, Test Tone),
 * gain scaling (0%–200%), mute/solo, optional RMS noise gate, soft-clipping limiter
 * (guaranteed no Int16 wrap-around), and peak/RMS dBFS metering.
 */
object AudioMixerEngine {
    private const val FULL_SCALE = 32767.0
    private const val SOFT_KNEE = 0.85 * FULL_SCALE
    private const val KNEE_HEADROOM = FULL_SCALE - SOFT_KNEE
    private const val CLIP_THRESHOLD = 32760

    /** Converts linear gain (0.0..2.0) to decibels, floored at [MeterLevel.MIN_DBFS]. */
    fun gainToDb(gain: Float): Float {
        if (gain <= 0f) return MeterLevel.MIN_DBFS
        return (20.0 * log10(gain.toDouble())).toFloat().coerceAtLeast(MeterLevel.MIN_DBFS)
    }

    /** Converts normalized linear amplitude (0.0..1.0+) to dBFS, clamped to [-96, 0]. */
    fun linearToDbfs(amplitude: Double): Float {
        if (amplitude <= 0.0) return MeterLevel.MIN_DBFS
        return (20.0 * log10(amplitude)).toFloat().coerceIn(MeterLevel.MIN_DBFS, 0f)
    }

    /** Converts a dBFS value to normalized linear amplitude. */
    fun dbfsToLinear(dbfs: Float): Double {
        if (dbfs <= MeterLevel.MIN_DBFS) return 0.0
        return 10.0.pow(dbfs.toDouble() / 20.0)
    }

    /**
     * Soft-knee limiter preventing Int16 overflow or wrap-around when summed channels
     * exceed full scale. Linear below 85% full scale; smooth tanh saturation above.
     */
    fun softLimit(sample: Double): Short {
        if (!sample.isFinite()) return 0
        val magnitude = abs(sample)
        val limited = if (magnitude <= SOFT_KNEE) {
            sample
        } else {
            val excess = (magnitude - SOFT_KNEE) / KNEE_HEADROOM
            val shaped = SOFT_KNEE + KNEE_HEADROOM * tanh(excess)
            if (sample < 0.0) -shaped else shaped
        }
        return limited.roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
    }

    /** Computes peak dBFS, RMS dBFS, and clipping indicator for a 16-bit PCM buffer. */
    fun measureLevel(samples: ShortArray, count: Int = samples.size): MeterLevel {
        val n = count.coerceIn(0, samples.size)
        if (n == 0) return MeterLevel.SILENT
        var peak = 0
        var sumSq = 0.0
        for (i in 0 until n) {
            val v = samples[i].toInt()
            val a = if (v == Short.MIN_VALUE.toInt()) 32768 else abs(v)
            if (a > peak) peak = a
            val d = v.toDouble() / FULL_SCALE
            sumSq += d * d
        }
        val peakNorm = (peak.toDouble() / FULL_SCALE).coerceAtMost(1.0)
        val rmsNorm = sqrt(sumSq / n.toDouble()).coerceAtMost(1.0)
        return MeterLevel(
            peakDbfs = linearToDbfs(peakNorm),
            rmsDbfs = linearToDbfs(rmsNorm),
            clipping = peak >= CLIP_THRESHOLD
        )
    }

    /**
     * Simple block-level RMS noise gate. When [enabled] and block RMS is below
     * [thresholdDb], attenuates the block to silence; otherwise returns a copy unchanged.
     */
    fun applyNoiseGate(
        samples: ShortArray,
        thresholdDb: Float,
        enabled: Boolean,
        count: Int = samples.size
    ): ShortArray {
        val n = count.coerceIn(0, samples.size)
        if (!enabled || n == 0) return samples.copyOf(n)
        val level = measureLevel(samples, n)
        return if (level.rmsDbfs < thresholdDb) {
            ShortArray(n)
        } else {
            samples.copyOf(n)
        }
    }

    /**
     * Mixes Microphone, Clip/Media Audio, and Test Tone into a single 16-bit PCM block.
     *
     * - If [AudioMixerState.micPermissionGranted] is false or [micPcm] is null, microphone
     *   safely falls back to silence without affecting Clip or Test Tone channels.
     * - Solo overrides non-solo channels; Mute silences its channel; Master mute silences output.
     * - Output samples pass through [softLimit] so summed signals never wrap around Int16.
     */
    fun mixBlock(
        state: AudioMixerState,
        micPcm: ShortArray?,
        clipPcm: ShortArray?,
        frameCount: Int,
        toneGenerator: TestToneGenerator? = null
    ): MixResult {
        val s = state.clamped()
        val totalSamples = frameCount.coerceAtLeast(0) * s.channelCount
        if (totalSamples == 0) {
            return MixResult(ShortArray(0), MixerMeters.SILENT)
        }

        val anySolo = s.anySolo()

        // 1. Microphone channel (with graceful permission-denied fallback + optional noise gate)
        val micActive = s.micPermissionGranted && !s.microphone.muted && (!anySolo || s.microphone.solo)
        val micProcessed = if (micActive && micPcm != null && micPcm.isNotEmpty()) {
            val usable = minOf(micPcm.size, totalSamples)
            val gated = applyNoiseGate(
                samples = micPcm,
                thresholdDb = s.microphone.noiseGateThresholdDb,
                enabled = s.microphone.noiseGateEnabled,
                count = usable
            )
            scaleSamples(gated, s.microphone.gain, totalSamples)
        } else {
            ShortArray(totalSamples)
        }
        val micMeter = if (micActive && micPcm != null) measureLevel(micProcessed) else MeterLevel.SILENT

        // 2. Clip / Media audio channel
        val clipActive = !s.clipAudio.muted && (!anySolo || s.clipAudio.solo)
        val clipProcessed = if (clipActive && clipPcm != null && clipPcm.isNotEmpty()) {
            scaleSamples(clipPcm, s.clipAudio.gain, totalSamples)
        } else {
            ShortArray(totalSamples)
        }
        val clipMeter = if (clipActive && clipPcm != null) measureLevel(clipProcessed) else MeterLevel.SILENT

        // 3. Test Tone / Ambience channel
        val toneActive = !s.testTone.muted && (!anySolo || s.testTone.solo) && s.testToneMode != TestToneMode.SILENCE
        val toneRaw = if (toneActive) {
            val gen = toneGenerator ?: TestToneGenerator()
            gen.generate(s.testToneMode, s.sampleRate.hz, s.stereo, frameCount)
        } else {
            ShortArray(totalSamples)
        }
        val toneProcessed = if (toneActive) {
            scaleSamples(toneRaw, s.testTone.gain, totalSamples)
        } else {
            ShortArray(totalSamples)
        }
        val toneMeter = if (toneActive) measureLevel(toneProcessed) else MeterLevel.SILENT

        // 4. Master bus sum + master gain + soft-limiter
        val out = ShortArray(totalSamples)
        if (!s.masterMuted && s.masterGain > 0f) {
            val masterGain = s.masterGain.toDouble()
            for (i in 0 until totalSamples) {
                val sum = (micProcessed[i].toDouble() +
                    clipProcessed[i].toDouble() +
                    toneProcessed[i].toDouble()) * masterGain
                out[i] = softLimit(sum)
            }
        }
        val masterMeter = if (s.masterMuted) MeterLevel.SILENT else measureLevel(out)

        return MixResult(
            mixedPcm = out,
            meters = MixerMeters(
                microphone = micMeter,
                clipAudio = clipMeter,
                testTone = toneMeter,
                master = masterMeter
            )
        )
    }

    private fun scaleSamples(input: ShortArray, gain: Float, targetSize: Int): ShortArray {
        val out = ShortArray(targetSize)
        if (gain <= 0f) return out
        val count = minOf(input.size, targetSize)
        val g = gain.toDouble()
        for (i in 0 until count) {
            out[i] = softLimit(input[i].toDouble() * g)
        }
        return out
    }

    /** Encodes 16-bit PCM samples to little-endian byte array (Android AudioRecord / RootEncoder format). */
    fun shortsToLittleEndianBytes(
        samples: ShortArray,
        out: ByteArray = ByteArray(samples.size * 2)
    ): ByteArray {
        val count = minOf(samples.size, out.size / 2)
        for (i in 0 until count) {
            val v = samples[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Decodes little-endian PCM16 bytes back into a [ShortArray]. */
    fun littleEndianBytesToShorts(bytes: ByteArray, byteCount: Int = bytes.size): ShortArray {
        val count = (byteCount.coerceIn(0, bytes.size)) / 2
        val out = ShortArray(count)
        for (i in 0 until count) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }
}
