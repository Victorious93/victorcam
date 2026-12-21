package com.victorious.cam.audio.mixer

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures the mixed PCM master bus from [AudioMixerController] and encodes it into an
 * AAC (.m4a) file compatible with [com.victorious.cam.record.ClipAudioMuxer].
 *
 * When [AudioRouting.toLiveCapture] is disabled, writes silence so the captured clip's
 * audio timeline remains continuous.
 */
class MixedAudioCaptureRecorder(context: Context) {
    private val controller = AudioMixerController.get(context.applicationContext)
    private val recording = AtomicBoolean(false)
    private val queue = LinkedBlockingQueue<ByteArray>(64)
    private var consumer: MixedPcmConsumer? = null
    private var worker: Thread? = null
    private var outputFile: File? = null
    private var lastError: Throwable? = null

    fun start(output: File, bitrateBps: Int = 128_000): Boolean {
        if (!recording.compareAndSet(false, true)) return false
        outputFile = output
        lastError = null
        queue.clear()
        val state = controller.state.value
        val sampleRate = state.sampleRate.hz
        val channels = state.channelCount

        val c = MixedPcmConsumer { pcm, _, _, _ ->
            if (!recording.get()) return@MixedPcmConsumer
            val bytes = if (controller.state.value.routing.toLiveCapture) {
                AudioMixerEngine.shortsToLittleEndianBytes(pcm)
            } else {
                ByteArray(pcm.size * 2)
            }
            queue.offer(bytes)
        }
        consumer = c
        controller.addConsumer(c)

        val t = Thread({ encodeLoop(output, sampleRate, channels, bitrateBps) }, "VictorCam-MixedAacEnc").apply {
            isDaemon = true
        }
        worker = t
        t.start()
        return true
    }

    fun stop(): Result<File> {
        recording.set(false)
        consumer?.let { controller.removeConsumer(it) }
        consumer = null
        try {
            worker?.join(2000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        worker = null
        val err = lastError
        val file = outputFile
        return when {
            err != null -> Result.failure(err)
            file != null && file.exists() -> Result.success(file)
            else -> Result.failure(IllegalStateException("Mixed AAC capture produced no file"))
        }
    }

    private fun encodeLoop(output: File, sampleRate: Int, channels: Int, bitrateBps: Int) {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var samplesEncoded = 0L

        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()

            while (recording.get() || queue.isNotEmpty()) {
                val chunk = queue.poll(30, TimeUnit.MILLISECONDS)
                if (chunk != null) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val toCopy = minOf(chunk.size, inBuf.remaining())
                            inBuf.put(chunk, 0, toCopy)
                            val ptsUs = (samplesEncoded * 1_000_000L) / sampleRate
                            codec.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
                            samplesEncoded += toCopy / (2 * channels)
                        }
                    }
                }
                val outRes = drainOutput(codec, muxer, bufferInfo, trackIndex, muxerStarted)
                trackIndex = outRes.first
                muxerStarted = outRes.second
            }

            // Signal EOS
            val eosIdx = codec.dequeueInputBuffer(10_000)
            if (eosIdx >= 0) {
                val ptsUs = (samplesEncoded * 1_000_000L) / sampleRate
                codec.queueInputBuffer(eosIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            var eos = false
            var attempts = 0
            while (!eos && attempts < 20) {
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (muxerStarted && outBuf != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            eos = true
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                    else -> attempts++
                }
            }
        } catch (t: Throwable) {
            lastError = t
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            if (muxerStarted) {
                try { muxer?.stop() } catch (_: Exception) { }
            }
            try { muxer?.release() } catch (_: Exception) { }
        }
    }

    private fun drainOutput(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        currentTrack: Int,
        started: Boolean
    ): Pair<Int, Boolean> {
        var trackIndex = currentTrack
        var muxerStarted = started
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, 0)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (muxerStarted && outBuf != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
                else -> return trackIndex to muxerStarted
            }
        }
    }
}
