package com.victorious.cam.streamout

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamOutSettingsTest {
    @Test fun presetsMapToSettings() {
        val s = StreamOutSettings.from(StreamQuality.FHD_1080, StreamAudio.MICROPHONE, autoReconnect = false)
        assertEquals(1920, s.width)
        assertEquals(1080, s.height)
        assertEquals(30, s.fps)
        assertEquals(6_000_000, s.videoBitrateBps)
        assertEquals(StreamAudio.MICROPHONE, s.audio)
        assertEquals(false, s.autoReconnect)
    }

    @Test fun validatedClampsEverything() {
        val s = StreamOutSettings(width = 4001, height = 3, fps = 240, videoKbps = 1, keyframeIntervalSec = 0, audioKbps = 9999, audioSampleRate = 22050).validated()
        assertEquals(1920, s.width)
        assertEquals(120, s.height)
        assertEquals(60, s.fps)
        assertEquals(250, s.videoKbps)
        assertEquals(1, s.keyframeIntervalSec)
        assertEquals(320, s.audioKbps)
        assertEquals(44_100, s.audioSampleRate)
    }

    @Test fun validatedMakesSizesEven() {
        val s = StreamOutSettings(width = 855, height = 481).validated()
        assertEquals(854, s.width)
        assertEquals(480, s.height)
    }

    @Test fun keeps48k() {
        assertEquals(48_000, StreamOutSettings(audioSampleRate = 48_000).validated().audioSampleRate)
    }

    @Test fun recommendedBitrate() {
        assertEquals(2_800, StreamOutSettings.recommendedKbps(1280, 720, 30))
        assertEquals(6_200, StreamOutSettings.recommendedKbps(1920, 1080, 30))
        assertEquals(250, StreamOutSettings.recommendedKbps(160, 120, 10))
        assertEquals(20_000, StreamOutSettings.recommendedKbps(7680, 4320, 60))
    }

    @Test fun everyPresetIsAlreadyValid() {
        StreamQuality.entries.forEach { q ->
            val s = StreamOutSettings(width = q.width, height = q.height, fps = q.fps, videoKbps = q.videoKbps)
            assertEquals(q.name, s, s.validated())
        }
    }
}
