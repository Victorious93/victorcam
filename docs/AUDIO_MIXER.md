# Audio Mixer

VictorCam includes a multi-channel 16-bit PCM audio mixer (`com.victorious.cam.audio.mixer`) for combining device microphone input, clip/media audio, and a reference test tone across live capture, stream-out, and local headphone monitoring.

> **Disclosure:** VictorCam is for privacy testing, streaming demos, and user-owned content only.

## Architecture

- **`AudioMixerModels.kt`**: Pure Kotlin data models (`AudioMixerState`, `ChannelState`, `AudioRouting`, `MeterLevel`, `MixerMeters`) and `AudioMixerCodec` for `audio_mixer.*` key/value serialization.
- **`AudioMixerEngine.kt`**: Pure 16-bit PCM mixing engine supporting:
  - **44.1 kHz / 48 kHz** mono or interleaved stereo
  - **3 input channels**: Microphone (with optional RMS noise gate), Clip / Media Audio, and Test Tone (`Silence`, `440 Hz`, `1 kHz` phase-continuous sine)
  - **0%–200% gain** per channel + master bus, per-channel **Mute** & **Solo**, and **Master Mute**
  - **Soft-knee tanh limiter** above 85% full scale so summed channels never wrap or overflow Int16
  - **Peak & RMS dBFS metering** per channel and on the master bus
- **`AudioMixerController.kt`**: Process-wide singleton managing `SharedPreferences` persistence, `PresetSettingsRegistry` registration under namespace `audio_mixer`, `AudioRecord` microphone capture with graceful permission-denied fallback (mutes mic while Clip & Test Tone continue running), optional `AudioTrack` local monitor, and thread-safe PCM consumer fan-out.
- **`MixerAudioSource.kt`**: RootEncoder `AudioSource` adapter wired into `StreamOutController` / `StreamOutPanel` via `StreamAudio.MIXER`.
- **`MixedAudioCaptureRecorder.kt`**: Encodes the mixed master PCM bus to AAC (`.m4a`) via `MediaCodec` + `MediaMuxer` for live capture clips.
- **`AudioMixerScreen.kt`**: Jetpack Compose UI styled in the Victorious neon palette (`#0B0F1A` / `#00E5FF` / `#FF2BD6`).

## Permissions & Dependencies

- **Zero new permissions** (reuses existing `RECORD_AUDIO` and `FOREGROUND_SERVICE_MICROPHONE`).
- **Zero new Gradle dependencies**.

## Device Verification Status

- Unit tests cover PCM mixing math, soft-limiting, mute/solo, noise gate, dBFS meters, test tone generation, mic-permission fallback, and preset serialization.
- **Not yet tested on a physical Android phone** (scheduled for the hardware device pass).
