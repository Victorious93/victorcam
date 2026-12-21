package com.victorious.cam.audio.mixer

import com.victorious.cam.streamout.StreamAudio
import com.victorious.cam.streamout.StreamOutSettings
import com.victorious.cam.streamout.StreamQuality
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AudioMixerEngineTest {

    @Test
    fun gainToDb_matchesExpectedDecibels() {
        assertEquals(MeterLevel.MIN_DBFS, AudioMixerEngine.gainToDb(0f), 0.01f)
        assertEquals(0f, AudioMixerEngine.gainToDb(1.0f), 0.01f)
        assertEquals(6.02f, AudioMixerEngine.gainToDb(2.0f), 0.05f)
        assertEquals(-6.02f, AudioMixerEngine.gainToDb(0.5f), 0.05f)
    }

    @Test
    fun mixBlock_scalesSingleChannelGainAccurately() {
        val state = AudioMixerState(
            stereo = false,
            micPermissionGranted = true,
            microphone = ChannelState(gain = 0.5f, muted = false, noiseGateEnabled = false),
            clipAudio = ChannelState(muted = true),
            testTone = ChannelState(muted = true),
            masterGain = 1.0f
        )
        val mic = ShortArray(64) { 10_000 }
        val res = AudioMixerEngine.mixBlock(state, micPcm = mic, clipPcm = null, frameCount = 64)
        assertEquals(64, res.mixedPcm.size)
        for (sample in res.mixedPcm) {
            assertEquals(5_000.toShort(), sample)
        }
    }

    @Test
    fun mixBlock_sumsMicAndClipCleanlyInLinearRegion() {
        val state = AudioMixerState(
            stereo = false,
            micPermissionGranted = true,
            microphone = ChannelState(gain = 1.0f, muted = false, noiseGateEnabled = false),
            clipAudio = ChannelState(gain = 1.0f, muted = false),
            testTone = ChannelState(muted = true),
            masterGain = 1.0f
        )
        val mic = ShortArray(32) { 4_000 }
        val clip = ShortArray(32) { 6_000 }
        val res = AudioMixerEngine.mixBlock(state, micPcm = mic, clipPcm = clip, frameCount = 32)
        for (sample in res.mixedPcm) {
            assertEquals(10_000.toShort(), sample)
        }
    }

    @Test
    fun softLimiter_preventsInt16OverflowAndWrapAroundAtMaxGain() {
        val state = AudioMixerState(
            stereo = false,
            micPermissionGranted = true,
            microphone = ChannelState(gain = 2.0f, muted = false, noiseGateEnabled = false),
            clipAudio = ChannelState(gain = 2.0f, muted = false),
            testTone = ChannelState(gain = 2.0f, muted = false),
            testToneMode = TestToneMode.TONE_1KHZ,
            masterGain = 2.0f
        )
        val loudPos = ShortArray(128) { 30_000 }
        val resPos = AudioMixerEngine.mixBlock(state, micPcm = loudPos, clipPcm = loudPos, frameCount = 128)
        for (sample in resPos.mixedPcm) {
            // Must remain strongly positive and never wrap negative
            assertTrue("Expected positive limited sample, got $sample", sample > 28_000)
            assertTrue(sample <= Short.MAX_VALUE)
        }

        val loudNeg = ShortArray(128) { -30_000 }
        val stateNoTone = state.copy(testTone = ChannelState(muted = true))
        val resNeg = AudioMixerEngine.mixBlock(stateNoTone, micPcm = loudNeg, clipPcm = loudNeg, frameCount = 128)
        for (sample in resNeg.mixedPcm) {
            // Must remain strongly negative and never wrap positive
            assertTrue("Expected negative limited sample, got $sample", sample < -28_000)
            assertTrue(sample >= Short.MIN_VALUE)
        }

        // Direct softLimit check for extreme / non-finite inputs
        assertEquals(Short.MAX_VALUE, AudioMixerEngine.softLimit(1_000_000.0))
        assertEquals((-32767).toShort(), AudioMixerEngine.softLimit(-1_000_000.0))
        assertEquals(0.toShort(), AudioMixerEngine.softLimit(Double.NaN))
        assertEquals(0.toShort(), AudioMixerEngine.softLimit(Double.POSITIVE_INFINITY))
    }

    @Test
    fun mixBlock_mutedChannelAndMasterMuteProduceSilence() {
        val mic = ShortArray(32) { 8_000 }
        val clip = ShortArray(32) { 5_000 }

        val mutedClipState = AudioMixerState(
            stereo = false,
            micPermissionGranted = true,
            microphone = ChannelState(gain = 1.0f, muted = false, noiseGateEnabled = false),
            clipAudio = ChannelState(gain = 1.0f, muted = true),
            testTone = ChannelState(muted = true)
        )
        val res1 = AudioMixerEngine.mixBlock(mutedClipState, micPcm = mic, clipPcm = clip, frameCount = 32)
        assertEquals(8_000.toShort(), res1.mixedPcm[0])
        assertEquals(MeterLevel.SILENT, res1.meters.clipAudio)

        val masterMutedState = mutedClipState.copy(masterMuted = true)
        val res2 = AudioMixerEngine.mixBlock(masterMutedState, micPcm = mic, clipPcm = clip, frameCount = 32)
        assertTrue(res2.mixedPcm.all { it == 0.toShort() })
        assertEquals(MeterLevel.SILENT, res2.meters.master)
    }

    @Test
    fun mixBlock_soloIsolatesSoloedChannelsAndRespectsMute() {
        val mic = ShortArray(32) { 3_000 }
        val clip = ShortArray(32) { 7_000 }

        val soloClip = AudioMixerState(
            stereo = false,
            micPermissionGranted = true,
            microphone = ChannelState(gain = 1.0f, muted = false, solo = false, noiseGateEnabled = false),
            clipAudio = ChannelState(gain = 1.0f, muted = false, solo = true),
            testTone = ChannelState(muted = false, solo = false)
        )
        val resSolo = AudioMixerEngine.mixBlock(soloClip, micPcm = mic, clipPcm = clip, frameCount = 32)
        assertEquals(7_000.toShort(), resSolo.mixedPcm[0])
        assertEquals(MeterLevel.SILENT, resSolo.meters.microphone)

        // Soloed + muted channel should still be silenced
        val soloAndMuted = soloClip.copy(clipAudio = soloClip.clipAudio.copy(muted = true))
        val resMuted = AudioMixerEngine.mixBlock(soloAndMuted, micPcm = mic, clipPcm = clip, frameCount = 32)
        assertTrue(resMuted.mixedPcm.all { it == 0.toShort() })
    }

    @Test
    fun noiseGate_attenuatesQuietSignalAndPassesLoudSignal() {
        // Quiet signal around -60 dBFS (~32 out of 32767)
        val quiet = ShortArray(64) { 32 }
        val gatedQuiet = AudioMixerEngine.applyNoiseGate(quiet, thresholdDb = -40f, enabled = true)
        assertTrue("Quiet block should be gated to silence", gatedQuiet.all { it == 0.toShort() })

        // Loud signal around -6 dBFS (~16384 out of 32767)
        val loud = ShortArray(64) { 16_384 }
        val gatedLoud = AudioMixerEngine.applyNoiseGate(loud, thresholdDb = -40f, enabled = true)
        assertArrayEquals(loud, gatedLoud)

        // Disabled gate passes quiet signal through
        val bypassed = AudioMixerEngine.applyNoiseGate(quiet, thresholdDb = -40f, enabled = false)
        assertArrayEquals(quiet, bypassed)
    }

    @Test
    fun measureLevel_computesPeakRmsDbfsAndClippingFlag() {
        val silent = ShortArray(64)
        val silentMeter = AudioMixerEngine.measureLevel(silent)
        assertEquals(MeterLevel.MIN_DBFS, silentMeter.peakDbfs, 0.01f)
        assertFalse(silentMeter.clipping)

        // Constant half-scale (~ -6.02 dBFS)
        val half = ShortArray(64) { 16_383 }
        val halfMeter = AudioMixerEngine.measureLevel(half)
        assertEquals(-6.02f, halfMeter.peakDbfs, 0.1f)
        assertEquals(-6.02f, halfMeter.rmsDbfs, 0.1f)
        assertFalse(halfMeter.clipping)

        // Full-scale triggers clipping indicator
        val full = ShortArray(64) { Short.MAX_VALUE }
        val fullMeter = AudioMixerEngine.measureLevel(full)
        assertEquals(0f, fullMeter.peakDbfs, 0.05f)
        assertTrue(fullMeter.clipping)
    }

    @Test
    fun testToneGenerator_silenceAndFrequencyAndStereoInterleaving() {
        val gen = TestToneGenerator()

        val silence = gen.generate(TestToneMode.SILENCE, 48_000, stereo = true, frameCount = 240)
        assertEquals(480, silence.size)
        assertTrue(silence.all { it == 0.toShort() })

        // 1 kHz at 48 kHz over 480 frames = 10 full cycles = ~20 zero crossings
        gen.reset()
        val tone1k = gen.generate(TestToneMode.TONE_1KHZ, 48_000, stereo = false, frameCount = 480)
        var crossings = 0
        for (i in 1 until tone1k.size) {
            if ((tone1k[i - 1] < 0 && tone1k[i] >= 0) || (tone1k[i - 1] >= 0 && tone1k[i] < 0)) {
                crossings++
            }
        }
        assertTrue("Expected ~20 zero crossings for 10 cycles of 1 kHz, got $crossings", crossings in 19..21)

        // Stereo copies identical sample to L and R
        gen.reset()
        val stereo440 = gen.generate(TestToneMode.TONE_440HZ, 44_100, stereo = true, frameCount = 100)
        assertEquals(200, stereo440.size)
        for (f in 0 until 100) {
            assertEquals(stereo440[f * 2], stereo440[f * 2 + 1])
        }
    }

    @Test
    fun testToneGenerator_isPhaseContinuousAcrossConsecutiveBlocks() {
        val gen = TestToneGenerator()
        val block1 = gen.generate(TestToneMode.TONE_440HZ, 44_100, stereo = false, frameCount = 100)
        val block2 = gen.generate(TestToneMode.TONE_440HZ, 44_100, stereo = false, frameCount = 100)

        val genContinuous = TestToneGenerator()
        val combined = genContinuous.generate(TestToneMode.TONE_440HZ, 44_100, stereo = false, frameCount = 200)

        for (i in 0 until 100) {
            assertEquals(combined[i], block1[i])
            assertTrue("Boundary discontinuity at $i", abs(combined[100 + i] - block2[i]) <= 1)
        }
    }

    @Test
    fun mixBlock_micPermissionDeniedSilencesMicWhileKeepingClipAndToneActive() {
        val state = AudioMixerState(
            stereo = false,
            micPermissionGranted = false,
            microphone = ChannelState(gain = 1.0f, muted = false, noiseGateEnabled = false),
            clipAudio = ChannelState(gain = 1.0f, muted = false),
            testTone = ChannelState(gain = 0.5f, muted = false),
            testToneMode = TestToneMode.TONE_1KHZ
        )
        val mic = ShortArray(64) { 20_000 }
        val clip = ShortArray(64) { 4_000 }

        val res = AudioMixerEngine.mixBlock(state, micPcm = mic, clipPcm = clip, frameCount = 64)
        // Mic meter must be silent because permission is denied
        assertEquals(MeterLevel.SILENT, res.meters.microphone)
        // Clip & test tone meters must be active
        assertTrue(res.meters.clipAudio.peakDbfs > -25f)
        assertTrue(res.meters.testTone.peakDbfs > -25f)
        assertTrue(res.meters.master.peakDbfs > -25f)
        // Master output must NOT include the 20_000 mic signal
        assertTrue("Mic leaked despite denied permission", res.mixedPcm.all { it < 15_000 })
    }

    @Test
    fun littleEndianConversion_roundTripsFullInt16Range() {
        val input = shortArrayOf(Short.MIN_VALUE, -12345, -1, 0, 1, 12345, Short.MAX_VALUE)
        val bytes = AudioMixerEngine.shortsToLittleEndianBytes(input)
        assertEquals(input.size * 2, bytes.size)
        val decoded = AudioMixerEngine.littleEndianBytesToShorts(bytes)
        assertArrayEquals(input, decoded)
    }

    @Test
    fun streamOutSettings_supportsMixerAudioMode() {
        val s = StreamOutSettings.from(StreamQuality.HD_720, audio = StreamAudio.MIXER)
        assertEquals(StreamAudio.MIXER, s.audio)
        assertEquals(44_100, s.audioSampleRate)
    }
}
