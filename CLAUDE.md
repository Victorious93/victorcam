# CLAUDE.md — VictorCam

Victorious Framework fleet app. Read this first, then [ARCHITECTURE.md](ARCHITECTURE.md) and [ROADMAP.md](ROADMAP.md). Next build item: ROADMAP C2 (C1, C1b and C1c done). Camera-intent behaviour is in docs/CAMERA_INTENT.md; the phone camera source and PiP scene are in docs/PHONE_CAMERA.md. The live controller (bubble, tile, notification, quick presets) is in `controller/` and docs/LIVE_CONTROLLER.md; new features add quick-preset settings through `PresetSettingsRegistry`. Stream-out and local preview are in docs/STREAM_OUT.md. The effects engine (E2) is in docs/EFFECTS.md.

## What it is

An OBS-style virtual camera feed for Android (`com.victorious.cam`, version 0.4.0-features-3, minSdk 26, target 35). Sources (video, image, loop, screen region, network stream, multi-feed mix) go through one `FramePipeline` with overlays, recording and scheduling. It answers the system camera intents through `CaptureHandlerActivity`. An optional `:xposed` module (root plus LSPosed) can substitute frames in apps the user allows. Intended use is privacy testing and streaming demos with the user's own content; not fraud, KYC or biometric bypass, or impersonation.

## Build and test

```bash
./gradlew assembleDebug test
```

CI (`.github/workflows/ci.yml`) runs that and packages the optional root module. Debug signing is in `keystore/README.md`.

## Where things live

`app/src/main/java/com/victorious/cam/`: `pipeline/`, `feed/`, `network/` (RTMP, SRT over UDP, NDI-over-RTP), `screen/` (MediaProjection), `overlay/`, `record/`, `schedule/`, `library/`, `audio/` (virtual mic), `controller/` (live controller), `scrcpy/` (PC helper setup), `streamout/` (push and local preview), `backup/`, `fleettheme/`, `camera/` (phone camera via CameraX), `scene/` (generic two-layer PiP scene), `effects/` (optional framing, colour, LUT and background segmentation stage), `ui/`. `xposed/` has `HookGate`, `HookDenylist`, `VictorCamCameraHook`, `SharedFrameTransport`. `module/` is the optional priv-app module; `docs/` covers SRT, NDI, scrcpy and the virtual mic.

## Rules for working here

- Never weaken the hook gate: explicit opt-in, per-app allow list, and `HookDenylist` refusing banking, payment, government-ID and KYC apps. Any change to it needs tests in `HookDenylistTest`.
- Do not add features that hide root, spoof device integrity or target identity checks. The root module must not either (`module/README.md`).
- The first-launch disclosure stays mandatory.
- Effects stay streaming effects: no face swap, face reshaping or anything aimed at liveness or identity checks. New frame stages implement `effects/FrameProcessor` and must not recycle their input.
- Keep the README's confidence table honest (SRT and NDI are partial).
- Keep docs true to the code; label claims [Certain], [Likely] or [Guessing].
- Never log or persist stream keys or SRT passphrases; show `StreamTarget.displayUrl` only.
- Open draft PRs. No releases unless the owner asks.

---
Victorious Framework · written 2026-12-12 from the code at 32f7fbe

## Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).
