# Scene Composer & Stand-by Scenes

**Package:** `com.victorious.cam.scene`  
**Intent:** Privacy testing, streaming demos, and user-owned content only.

## Overview

VictorCam's Scene Composer adds OBS-style multi-layer overlays and one-tap stand-by / hold cards directly inside the shared `FramePipeline`, so every consumer (in-app preview, camera-intent capture, MJPEG preview, and RTMP/SRT/RTSP stream-out) sees the exact same composed output.

## Components

| File | Role |
|---|---|
| `SceneModels.kt` | Immutable `SceneDefinition`, `OverlayLayer` (`TEXT_BANNER`, `CLOCK_WATERMARK`, `IMAGE_BADGE`), `CornerAnchor`, `StandbyScene`, and `StandbyTemplate` (`LIVE`, `BRB`, `STARTING_SOON`, `PRIVACY_HOLD`, `CUSTOM`) with clamping, z-order CRUD, and countdown math. |
| `SceneCodec.kt` | Pure-Kotlin flat map and JSON codec under the `scene_composer` namespace for `SharedPreferences` persistence and Live Controller quick presets. |
| `SceneCompositor.kt` | Thread-safe `FrameProcessor` stage that composites visible ordered layers onto live frames or replaces outgoing frames with a rendered stand-by card. Includes `renderPreview` for the Compose editor. |
| `SceneComposerController.kt` | App-wide singleton that persists scene state, registers with `PresetSettingsRegistry`, and chains `SceneCompositor` after `EffectsProcessor` on attached `FramePipeline` instances without clobbering existing stages. |
| `SceneComposerScreen.kt` | Neon-themed Jetpack Compose screen with a 16:9 interactive preview (drag-to-reposition), one-tap Stand-by strip, layer reorder/visibility/delete controls, and a selected-layer inspector. |

## Pipeline & Quick Presets

- **Pipeline stage:** `MainScreen` attaches `EffectsController` and then `SceneComposerController` to `FramePipeline`. `SceneComposerController.attach` wraps any upstream `FrameProcessor` in a `FrameProcessorChain` so effects run first and scene overlays / stand-by cards run second.
- **Stand-by override:** When any template other than `LIVE` is active, `SceneCompositor.process` replaces the outgoing frame with the rendered stand-by card. Tapping **Live** or **Return to Live Feed** immediately restores the live camera/video feed.
- **Quick presets:** `VictorCamApp.onCreate()` registers `scene_composer` with `PresetSettingsRegistry`, so saving or restoring a Live Controller quick preset captures and restores the active scene layers and stand-by state.

## Permissions & Dependencies

- **New Android permissions:** None.
- **New Gradle dependencies:** None.

## Hardware Verification

Not yet tested on a physical phone; tracked under the device pass (`ROADMAP.md` C2).
