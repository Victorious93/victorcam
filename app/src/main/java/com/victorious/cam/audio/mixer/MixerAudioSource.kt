package com.victorious.cam.audio.mixer

import android.content.Context
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import java.util.concurrent.atomic.AtomicBoolean

/**
 * RootEncoder [AudioSource] backed by [AudioMixerController].
 *
 * Forwards mixed 16-bit little-endian PCM frames to RootEncoder's AAC encoder when
 * [AudioRouting.toStreamOut] is enabled, or sends matching silence frames when stream-out
 * routing is toggled off so the RTMP/SRT/RTSP audio timeline never stalls.
 */
class MixerAudioSource(context: Context) : AudioSource() {
    private val controller = AudioMixerController.get(context.applicationContext)
    private val running = AtomicBoolean(false)
    private var consumer: MixedPcmConsumer? = null

    override fun create(
        sampleRate: Int,
        isStereo: Boolean,
        echoCanceler: Boolean,
        noiseSuppressor: Boolean
    ): Boolean {
        val targetRate = if (sampleRate == AudioSampleRate.HZ_48000.hz) {
            AudioSampleRate.HZ_48000
        } else {
            AudioSampleRate.HZ_44100
        }
        val cur = controller.state.value
        if (cur.sampleRate != targetRate || cur.stereo != isStereo) {
            controller.update(cur.copy(sampleRate = targetRate, stereo = isStereo))
        }
        return true
    }

    override fun start(getMicrophoneData: GetMicrophoneData) {
        if (!running.compareAndSet(false, true)) return
        this.getMicrophoneData = getMicrophoneData
        val c = MixedPcmConsumer { pcm, _, _, timestampUs ->
            if (!running.get()) return@MixedPcmConsumer
            val bytes = if (controller.state.value.routing.toStreamOut) {
                AudioMixerEngine.shortsToLittleEndianBytes(pcm)
            } else {
                ByteArray(pcm.size * 2)
            }
            getMicrophoneData.inputPCMData(Frame(bytes, 0, bytes.size, timestampUs))
        }
        consumer = c
        controller.addConsumer(c)
    }

    override fun stop() {
        if (!running.compareAndSet(true, false)) return
        consumer?.let { controller.removeConsumer(it) }
        consumer = null
        getMicrophoneData = null
    }

    override fun release() {
        stop()
    }

    override fun isRunning(): Boolean = running.get()
}
