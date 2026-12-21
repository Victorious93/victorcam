# Roadmap — VictorCam

Victorious Framework · 2026-12-12. One PR per item. Draft PRs only; no release without the owner's word.

| # | Item | Why | Done when |
|---|---|---|---|
| C1 | ~~Refuse apps that embed identity-verification SDKs~~ Done in #8 | Package-name matching misses KYC SDKs inside other apps (ARCHITECTURE §4.1). | At hook time `HookGate` also refuses a target whose class loader holds known KYC or liveness SDK packages (Onfido, Jumio, Veriff, Persona, Sumsub, Socure, Incode, FaceTec and similar), with tests, and the allow-list screen shows why an app was refused. |
| C1b | ~~Stock camera-intent path returns real output~~ Done in #9; video from the live feed done in #10 | The intent handler returned placeholder bytes and an unbacked Uri for "demo feed", and copied raw image bytes to EXTRA_OUTPUT. | JPEG output, live feed frame for stills, FileProvider results, tests (`docs/CAMERA_INTENT.md`). |
| C1c | ~~Audio for live-feed clips~~ Done in #12 (AAC soundtrack file) | Live-feed clips had no sound. | Pick-an-AAC-file soundtrack muxed into the clip, looped/cut to length, tests. Capturing a source's own audio into the clip remains open. |
| C6 | ~~Live controller~~ Done (bubble, notification, Quick Settings tile, five quick presets) | Switching or pausing the feed meant leaving the app in front. | See `docs/LIVE_CONTROLLER.md`. Needs a device pass (C2). |
| R4 | ~~Phone camera as a source, with picture-in-picture~~ Done in #13 | Rival apps use the real camera as a source. | CameraX source (lens, resolution, fps, torch, tap-to-focus), generic two-layer scene with movable, resizable PiP, permission handling, tests (`docs/PHONE_CAMERA.md`). Device check falls under C2. |
| S1 | ~~Stream out over RTMP / SRT / RTSP, local MJPEG preview, PC helper~~ Merged in #14 | Rival analysis #1: rivals stream to OBS and PCs. | RootEncoder push, reconnect, LAN preview with session key, OBS/ffmpeg helper scripts, tests (`docs/STREAM_OUT.md`). Follow-ups: adaptive bitrate, saved encrypted destinations, phone-side RTSP server, WHIP. |
| E2 | Effects engine (rival analysis #2), in PR | Rivals offer background blur, filters and framing. | Pluggable `FrameProcessor` stage on `FramePipeline`: background blur/colour/image via on-device segmentation, colour presets, `.cube` LUTs, zoom/pan/rotate/mirror, on/off, tests (`docs/EFFECTS.md`). Follow-ups: GPU path, bitmap readback for video/network sources, effect presets in the feed library, device timing. |
| R5 | Phone-to-Phone Remote Camera (in PR) | Pair two VictorCam phones so Phone B uses Phone A's camera over Wi-Fi/Mesh or a relay URL. | Pairing URI + pure-Kotlin QR, authenticated Host MJPEG/control server & foreground service, Receiver `RemoteCameraFeedSource` with reconnect, Compose UI, tests (`docs/REMOTE_CAMERA.md`). Hardware pass under C2. |
| C2 | Device pass (in-app self-test & compatibility matrix in PR; physical run pending) | No hardware verification yet. | In-app self-test runner, API 26–36 compatibility matrix (`docs/DEVICE_COMPATIBILITY.md`), and redacted report export ready; physical run on Moto G Play 2026 / OnePlus 7T still pending. |
| C3 | Root module flash test | Untested on Magisk, KernelSU, APatch. | Install, boot and uninstall recorded for each. |
| C4 | SRT via libsrt (optional) | SRT **ingest** is TS over UDP. (SRT **output** already uses RootEncoder's native SRT client, see S1.) | Decide whether to vendor libsrt; if yes, caller and listener modes with tests. |
| C5 | First release | None published. | Signed release from CI, only when the owner asks. |
