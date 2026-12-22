package com.victorious.cam.testpattern

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.victorious.cam.audio.mixer.AudioMixerController
import com.victorious.cam.audio.mixer.TestToneGenerator
import com.victorious.cam.audio.mixer.TestToneMode

/** Pure helpers that cut a 1 kHz beep pulse into mixer-sized blocks. */
object SyncBeepMath {
    const val SAMPLE_RATE = 44_100
    const val BEEP_MS = 80
    const val BLOCK_MS = 20

    /** One 80 ms, 44.1 kHz stereo 1 kHz beep from the audio mixer's [TestToneGenerator]. */
    fun beepPcm(): ShortArray {
        val frames = SAMPLE_RATE * BEEP_MS / 1000
        val pcm = TestToneGenerator(amplitude = 0.5).generate(TestToneMode.TONE_1KHZ, SAMPLE_RATE, true, frames)
        // Short fade in/out (5 ms) to avoid clicks.
        val fade = SAMPLE_RATE * 5 / 1000
        for (f in 0 until fade) {
            val g = f.toDouble() / fade
            val a = f * 2
            val b = (frames - 1 - f) * 2
            pcm[a] = (pcm[a] * g).toInt().toShort()
            pcm[a + 1] = (pcm[a + 1] * g).toInt().toShort()
            pcm[b] = (pcm[b] * g).toInt().toShort()
            pcm[b + 1] = (pcm[b + 1] * g).toInt().toShort()
        }
        return pcm
    }

    /** Splits interleaved stereo PCM into 20 ms blocks, the size the audio mixer consumes. */
    fun splitIntoBlocks(pcm: ShortArray, sampleRate: Int = SAMPLE_RATE, channels: Int = 2): List<ShortArray> {
        val blockSamples = (sampleRate * BLOCK_MS / 1000) * channels
        if (blockSamples <= 0 || pcm.isEmpty()) return emptyList()
        val out = ArrayList<ShortArray>()
        var i = 0
        while (i < pcm.size) {
            val end = minOf(i + blockSamples, pcm.size)
            out += pcm.copyOfRange(i, end)
            i = end
        }
        return out
    }
}

/**
 * Plays the A/V sync beep on the phone speaker and, when the audio mixer engine is already
 * running (stream-out or live capture using mixer audio), also feeds it into the mixer's clip
 * channel so recordings and streams carry the beep. Needs no permission.
 */
class SyncBeepPlayer(context: Context) {
    private val appContext = context.applicationContext
    private var track: AudioTrack? = null
    private val pcm: ShortArray by lazy { SyncBeepMath.beepPcm() }

    fun play() {
        try {
            val t = track ?: createTrack().also { track = it }
            if (t != null) {
                t.pause()
                t.flush()
                t.write(pcm, 0, pcm.size)
                t.play()
            }
        } catch (_: Throwable) {
            // Audio output unavailable: the visual flash still works.
        }
        feedMixer()
    }

    private fun feedMixer() {
        try {
            val mixer = AudioMixerController.get(appContext)
            if (!mixer.isRunning.value) return
            val s = mixer.state.value
            if (s.sampleRate.hz != SyncBeepMath.SAMPLE_RATE || !s.stereo) return
            SyncBeepMath.splitIntoBlocks(pcm).forEach { mixer.submitClipPcm(it) }
        } catch (_: Throwable) {
            // Mixer unavailable: local beep only.
        }
    }

    private fun createTrack(): AudioTrack? = try {
        val bytes = pcm.size * 2
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SyncBeepMath.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bytes.coerceAtLeast(4096))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    } catch (_: Throwable) {
        null
    }

    fun release() {
        try {
            track?.release()
        } catch (_: Throwable) {
        }
        track = null
    }
}
