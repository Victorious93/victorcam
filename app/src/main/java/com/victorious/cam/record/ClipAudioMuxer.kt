package com.victorious.cam.record

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.victorious.cam.capture.ClipAudioTimeline
import java.io.File
import java.nio.ByteBuffer

/**
 * Adds a user-chosen AAC soundtrack to a recorded video-only MP4, without re-encoding.
 * Video samples are copied as they are; audio is looped or cut to the video's length.
 */
class ClipAudioMuxer(context: Context) {
    private val appContext = context.applicationContext

    /** Why a file can't be used, or null if it's a usable AAC audio file. */
    fun probe(audio: Uri): String? {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(appContext, audio, null)
            val idx = firstTrack(ex, "audio/") ?: return "That file has no audio track."
            val mime = ex.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)
            if (ClipAudioTimeline.isMuxableMime(mime)) null
            else "Only AAC audio (.m4a / .aac in MP4) can be added; this file is $mime."
        } catch (e: Exception) {
            "Could not read that audio file."
        } finally {
            ex.release()
        }
    }

    fun merge(video: File, audio: Uri, output: File): Result<File> {
        val vEx = MediaExtractor()
        val aEx = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        return try {
            vEx.setDataSource(video.absolutePath)
            aEx.setDataSource(appContext, audio, null)
            val vTrack = firstTrack(vEx, "video/") ?: error("recorded clip has no video track")
            val aTrack = firstTrack(aEx, "audio/") ?: error("audio file has no audio track")
            val aFormat = aEx.getTrackFormat(aTrack)
            check(ClipAudioTimeline.isMuxableMime(aFormat.getString(MediaFormat.KEY_MIME))) { "audio is not AAC" }
            vEx.selectTrack(vTrack)
            aEx.selectTrack(aTrack)

            val m = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            val vOut = m.addTrack(vEx.getTrackFormat(vTrack))
            val aOut = m.addTrack(aFormat)
            m.start()
            started = true

            val buffer = ByteBuffer.allocate(BUFFER_BYTES)
            val info = MediaCodec.BufferInfo()

            // Video as-is; remember where it ends.
            var videoEndUs = 0L
            while (true) {
                val size = vEx.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, vEx.sampleTime, vEx.sampleFlags)
                m.writeSampleData(vOut, buffer, info)
                videoEndUs = maxOf(videoEndUs, vEx.sampleTime)
                vEx.advance()
            }
            check(videoEndUs > 0) { "recorded clip is empty" }

            // One pass to learn the audio's length, then write it looped / cut to the video.
            val ptsList = ArrayList<Long>()
            while (aEx.sampleTime >= 0 && (ptsList.isEmpty() || aEx.sampleTime - ptsList.first() < ClipAudioTimeline.MAX_AUDIO_SCAN_US)) {
                ptsList.add(aEx.sampleTime)
                if (!aEx.advance()) break
            }
            val timeline = ClipAudioTimeline(ptsList.firstOrNull() ?: 0L, ClipAudioTimeline.durationOf(ptsList), videoEndUs + VIDEO_TAIL_US)
            repeat(timeline.passesNeeded()) { pass ->
                aEx.seekTo(ptsList.first(), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                while (true) {
                    val size = aEx.readSampleData(buffer, 0)
                    if (size < 0) break
                    val pts = timeline.ptsFor(pass, aEx.sampleTime)
                    if (pts == null) break
                    info.set(0, size, pts, aEx.sampleFlags)
                    m.writeSampleData(aOut, buffer, info)
                    if (!aEx.advance()) break
                }
            }
            m.stop()
            started = false
            Result.success(output)
        } catch (e: Exception) {
            output.delete()
            Result.failure(e)
        } finally {
            try { if (started) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            vEx.release()
            aEx.release()
        }
    }

    private fun firstTrack(ex: MediaExtractor, mimePrefix: String): Int? =
        (0 until ex.trackCount).firstOrNull {
            ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(mimePrefix) == true
        }

    private companion object {
        const val BUFFER_BYTES = 2 * 1024 * 1024
        /** One 30 fps frame, so the audio covers the last video frame. */
        const val VIDEO_TAIL_US = 33_000L
    }
}
