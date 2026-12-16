# Phone camera source and picture-in-picture

Victorious Framework · written 2026-12-14. Labels: [Certain] read in the code, [Likely] strong inference, [Guessing] assumption.

VictorCam can use **this phone's own camera** as a feed source, alone or composited with media in a picture-in-picture (PiP) scene. Open it from the main screen: **Phone camera + picture-in-picture**.

## What it does

| Piece | Where | Notes |
|---|---|---|
| Phone camera source | `camera/PhoneCameraFeedSource.kt` | CameraX `ImageAnalysis` (RGBA) inside VictorCam's process. Front/back, 480p/720p/1080p request, 15/24/30/60 fps target, torch, front mirroring, tap-to-focus. A normal `FeedSource` (`FeedSourceKind.PHONE_CAMERA`), so it also appears in the main source list. |
| Camera maths | `camera/CameraMath.kt` | Rotation, tap point to sensor point (undoes rotation and mirroring), AE fps range choice, frame throttle. Pure, unit-tested. |
| Permission | `camera/CameraPermission*.kt` | Pure state decision (granted / ask / explain then ask / open settings) plus the Android checks. |
| Two-layer scene | `scene/TwoLayerSceneSource.kt` | Generic: any two `FeedSource`s. Each renders into a private `FramePipeline`; a loop composites them into the screen's pipeline. Later scenes can reuse it. |
| Compositor | `scene/TwoLayerCompositor.kt` | Base layer full-frame (fill or fit), second layer in a rounded window with a cyan-to-magenta border. |
| PiP geometry | `scene/SceneGeometry.kt`, `scene/TwoLayerScene.kt` | `PipWindow` (move, pinch, size, shape, corner snap, all clamped inside the frame), fill/fit maths, hit testing. Pure, unit-tested. |
| Video for scenes | `scene/DecodedVideoFeedSource.kt`, `scene/YuvToArgb.kt` | ExoPlayer decodes into an `ImageReader` (YUV_420_888), converted to bitmaps (long edge up to 1280 px, muted). Needed because the existing video source renders to a GL surface with no bitmap read-back. |
| Screen | `ui/screens/PhoneCameraScreen.kt` | Permission card, camera controls, media layer (camera only, image, looping video, screen), camera-over-media or media-over-camera, size slider, shape, corner snap, drag to move, pinch to resize, tap to focus. |

## How it plugs in

```
PhoneCameraFeedSource ──▶ private FramePipeline A ─┐
media (image · video · screen) ──▶ private pipeline B ─┴─▶ TwoLayerCompositor ──▶ screen FramePipeline ──▶ preview · LiveFeed (camera-intent stills and clips)
```

[Certain] When the scene starts it registers its output pipeline in `LiveFeed.registry`, so while the screen runs, "Use current VictorCam feed frame" and live-feed clips in the camera-intent handler get the composite, not a single layer.

## Permissions and dependencies

[Certain] No new permissions or libraries: `android.permission.CAMERA` and CameraX 1.4.0 (`camera-camera2`, `camera-lifecycle`) were already in the app. The camera stays optional (`android.hardware.camera` is `required="false"`). The app asks for CAMERA only when you use the phone camera; if it was refused for good, the screen links to app settings.

## Limits

- [Certain] Nothing here has run on a phone yet. Only the pure maths is unit-tested.
- [Likely] Android closes the camera while VictorCam is in the background (no camera foreground service), so the camera layer freezes while another app is in front; it should resume when you come back.
- [Likely] Bitmap compositing costs CPU and memory; 1080p at 60 fps may drop frames on older phones. 720p at 30 fps is the default.
- [Guessing] Some decoders may not deliver YUV_420_888 to an `ImageReader`; then the video layer stays empty.
- The disclosure, the KYC SDK gate and the hook denylist are unchanged. This is for privacy testing, streaming demos and your own content, not for fraud, KYC or biometric bypass, or impersonation.
