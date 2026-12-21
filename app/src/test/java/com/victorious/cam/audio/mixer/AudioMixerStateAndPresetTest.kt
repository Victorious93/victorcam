package com.victorious.cam.audio.mixer

import com.victorious.cam.controller.PresetSettings
import com.victorious.cam.controller.PresetSettingsProvider
import com.victorious.cam.controller.PresetSettingsRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioMixerStateAndPresetTest {

    @Test
    fun stateClamped_enforcesGainAndNoiseGateBounds() {
        val wild = AudioMixerState(
            microphone = ChannelState(gain = 9.5f, noiseGateThresholdDb = -120f),
            clipAudio = ChannelState(gain = -3f),
            testTone = ChannelState(gain = 4f),
            masterGain = 5f
        ).clamped()

        assertEquals(ChannelState.MAX_GAIN, wild.microphone.gain, 0.001f)
        assertEquals(ChannelState.MIN_NOISE_GATE_DB, wild.microphone.noiseGateThresholdDb, 0.001f)
        assertEquals(ChannelState.MIN_GAIN, wild.clipAudio.gain, 0.001f)
        assertEquals(ChannelState.MAX_GAIN, wild.testTone.gain, 0.001f)
        assertEquals(ChannelState.MAX_GAIN, wild.masterGain, 0.001f)
    }

    @Test
    fun isChannelAudible_respectsPermissionMuteSoloAndMasterMute() {
        val base = AudioMixerState(
            micPermissionGranted = false,
            microphone = ChannelState(gain = 1f, muted = false),
            clipAudio = ChannelState(gain = 1f, muted = false),
            testTone = ChannelState(gain = 0.5f, muted = true)
        )
        assertFalse(base.isChannelAudible(MixerChannelId.MICROPHONE))
        assertTrue(base.isChannelAudible(MixerChannelId.CLIP_AUDIO))
        assertFalse(base.isChannelAudible(MixerChannelId.TEST_TONE))

        val withPerm = base.copy(micPermissionGranted = true)
        assertTrue(withPerm.isChannelAudible(MixerChannelId.MICROPHONE))

        val soloMic = withPerm.withChannel(MixerChannelId.MICROPHONE, withPerm.microphone.copy(solo = true))
        assertTrue(soloMic.isChannelAudible(MixerChannelId.MICROPHONE))
        assertFalse(soloMic.isChannelAudible(MixerChannelId.CLIP_AUDIO))

        val masterMuted = soloMic.copy(masterMuted = true)
        assertFalse(masterMuted.isChannelAudible(MixerChannelId.MICROPHONE))
    }

    @Test
    fun codec_roundTripsAllFields() {
        val original = AudioMixerState(
            sampleRate = AudioSampleRate.HZ_48000,
            stereo = false,
            microphone = ChannelState(
                gain = 1.35f,
                muted = true,
                solo = false,
                noiseGateEnabled = false,
                noiseGateThresholdDb = -32f
            ),
            clipAudio = ChannelState(gain = 0.75f, muted = false, solo = true),
            testTone = ChannelState(gain = 0.4f, muted = false, solo = false),
            testToneMode = TestToneMode.TONE_440HZ,
            masterGain = 1.1f,
            masterMuted = true,
            routing = AudioRouting(
                toLiveCapture = false,
                toStreamOut = true,
                toLocalMonitor = true
            )
        )

        val encoded = AudioMixerCodec.encode(original)
        assertTrue(encoded.keys.all { it.startsWith("audio_mixer.") })

        val decoded = AudioMixerCodec.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun codec_ignoresCorruptValuesAndFallsBackSafely() {
        val fallback = AudioMixerState()
        val corrupt = mapOf(
            AudioMixerCodec.KEY_SAMPLE_RATE to "NOT_A_RATE",
            AudioMixerCodec.KEY_MIC_GAIN to "not-a-float",
            AudioMixerCodec.KEY_STEREO to "maybe",
            AudioMixerCodec.KEY_TONE_MODE to "9999HZ",
            AudioMixerCodec.KEY_MASTER_GAIN to "99.0"
        )
        val decoded = AudioMixerCodec.decode(corrupt, fallback)
        assertEquals(fallback.sampleRate, decoded.sampleRate)
        assertEquals(fallback.microphone.gain, decoded.microphone.gain, 0.001f)
        assertEquals(fallback.stereo, decoded.stereo)
        assertEquals(fallback.testToneMode, decoded.testToneMode)
        assertEquals(ChannelState.MAX_GAIN, decoded.masterGain, 0.001f)
    }

    @Test
    fun presetSettings_capturesAndRestoresAudioMixerNamespaceOnly() = runTest {
        var current = AudioMixerState(
            sampleRate = AudioSampleRate.HZ_48000,
            microphone = ChannelState(gain = 1.5f, muted = true, noiseGateEnabled = true, noiseGateThresholdDb = -50f),
            clipAudio = ChannelState(gain = 0.8f, muted = false),
            masterGain = 1.2f
        )

        val provider = object : PresetSettingsProvider {
            override val namespace: String = AudioMixerCodec.NAMESPACE
            override fun capture(): Map<String, String> = AudioMixerCodec.encode(current)
            override suspend fun restore(values: Map<String, String>) {
                current = AudioMixerCodec.decode(values, fallback = current)
            }
        }

        PresetSettingsRegistry.register(provider)
        try {
            val captured = PresetSettings.capture(listOf(provider))
            assertTrue(captured.containsKey(AudioMixerCodec.KEY_MIC_GAIN))
            assertEquals("1.5", captured[AudioMixerCodec.KEY_MIC_GAIN])

            // Mutate current and restore from captured snapshot (plus a foreign key that must be ignored)
            current = AudioMixerState()
            val withForeign = captured + ("source.kind" to "IMAGE")
            PresetSettings.restore(listOf(provider), withForeign)

            assertEquals(AudioSampleRate.HZ_48000, current.sampleRate)
            assertEquals(1.5f, current.microphone.gain, 0.001f)
            assertTrue(current.microphone.muted)
            assertEquals(0.8f, current.clipAudio.gain, 0.001f)
            assertEquals(1.2f, current.masterGain, 0.001f)
        } finally {
            PresetSettingsRegistry.unregister(AudioMixerCodec.NAMESPACE)
        }
    }
}
