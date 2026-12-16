# Architecture — VictorCam

Victorious Framework · written 2026-12-12 from the code at 32f7fbe. Labels: [Certain] read in the code, [Likely] strong inference, [Guessing] assumption.

## 1. Modules

| Module | Role | Tests |
|---|---|---|
| `:app` | Compose UI, sources, pipeline, overlays, recorder, scheduler, Room presets, fleet theme | 24 test files |
| `:xposed` | Optional LSPosed module: camera hook, frame substitution, gate and denylist | 2 test files (denylist, substitution engine) |

## 2. Frame flow

```
sources: ExoPlayer (file, loop, network) · bitmap · MediaProjection region · MultiFeedMixer · phone camera (CameraX)
         · TwoLayerSceneSource (camera + media PiP; docs/PHONE_CAMERA.md)
        └──▶ FramePipeline ─(optional FrameProcessor: effects)─▶ OverlayCompositor ──▶ preview · recorder · CaptureHandlerActivity result
                                   ├──▶ LiveFeed ──▶ streamout: RootEncoder RTMP/SRT/RTSP push · MJPEG LAN preview
                                   └──▶ SharedFrameTransport (versioned, backpressure) ──▶ :xposed hook in allowed apps
```

The scrcpy path is separate: a Linux helper turns the phone's camera or screen into a v4l2loopback webcam on the PC and does not feed the on-device pipeline.

## 3. Surfaces

[Certain] from `app/src/main/AndroidManifest.xml`:
- `MainActivity` (launcher).
- `CaptureHandlerActivity`: answers `IMAGE_CAPTURE`, `VIDEO_CAPTURE` and `STILL_IMAGE_CAMERA`, so another app's "take a photo" request can be answered with feed content if the user picks VictorCam.
- `FleetThemeChangedReceiver`: exported; only refreshes the theme.
- `LiveControllerService` (foreground, `specialUse`), `FeedTileService` (Quick Settings tile), `ControllerActionReceiver` (not exported): the live controller, see docs/LIVE_CONTROLLER.md.
- Permissions: camera, microphone, internet, media images and video, media-projection foreground service, notifications, exact alarms, boot completed, display over other apps (user-granted), special-use foreground service.
- `:xposed` declares an empty default scope; the user adds apps in LSPosed, and `HookGate` also needs the in-app opt-in and allow-list entry, and refuses anything `HookDenylist.isDenied` matches.

## 4. Known gaps

1. **[Certain] The denylist matches package names only** (an exact list plus tokens such as `bank`, `wallet`, `kyc`). [Likely] Apps that embed an identity-verification SDK under an unrelated package name (for example ride-share driver, delivery, dating or exchange apps that run selfie or ID checks) pass the check, so the stated "not for KYC bypass" rule is not fully enforced. See ROADMAP C1.
2. **[Certain] No device-testing claims** in the README; nothing is verified on hardware.
3. **[Certain] SRT ingest is MPEG-TS over UDP, not full libsrt (SRT output uses RootEncoder, see docs/STREAM_OUT.md); native NDI is not available** (`docs/SRT.md`, `docs/NDI.md`).
4. **[Certain] Root module not flash-tested** (per `module/README.md` scope; no test record in the repo).
5. **[Certain] No release published.**
