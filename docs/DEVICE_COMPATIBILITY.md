# VictorCam Device & Android Compatibility Matrix

> **Disclosure:** VictorCam (`com.victorious.cam`) is for privacy testing, streaming demos, and user-owned content only. The optional root/LSPosed path enforces the hardcoded banking/payment/government-ID/KYC denylist and embedded KYC-SDK gate at all times.

## 1. Android API Level Matrix (API 26–36+)

| Feature Path | API 26–28 (Android 8–9) | API 29–30 (Android 10–11) | API 31–32 (Android 12–12L) | API 33–34 (Android 13–14) | API 35 (Android 15) | API 36+ (Android 16+) |
|---|---|---|---|---|---|---|
| Stock Camera Intent (Photo + Video + AAC) | Supported | Supported | Supported | Supported | Supported | Supported |
| Live Feed Capture & MediaStore Export | Supported | Supported | Supported | Supported | Supported | Supported |
| Stream-Out (RTMP/SRT/RTSP + Local MJPEG) | Supported | Supported | Supported | Supported | Supported | Supported |
| Phone Camera Source + Two-Layer PiP | Supported | Supported | Supported | Supported | Supported | Supported |
| On-Device Effects (Blur / Filters / LUTs / Framing) | Partial (check latency) | Supported | Supported | Supported | Supported (16 KB LiteRT) | Supported (16 KB LiteRT) |
| Live Controller (Bubble + QS Tile + Notification) | Supported | Supported | Supported | Supported (POST_NOTIFICATIONS) | Supported (typed FGS) | Supported (verify FGS timeouts) |
| scrcpy Desktop Bridge (ADB) | Supported | Supported | Supported | Supported | Supported | Supported |
| Optional Root / LSPosed Camera2 Hook + KYC Gate | Needs Setup (root) | Needs Setup (root) | Needs Setup (root) | Needs Setup (root) | Needs Setup (root) | Needs Setup (root) |

### Key API-Tier Notes
- **API 26–28 (Android 8–9):** Baseline `minSdk = 26`. Hardware vs software MediaCodec detection falls back to codec name prefix heuristics (`OMX.google.` / `c2.android.`).
- **API 29–30 (Android 10–11):** Scoped storage and `MediaCodecInfo.isSoftwareOnly` available.
- **API 31–32 (Android 12–12L):** Foreground-service start restrictions apply; CameraX 1.4 and LiteRT segmentation supported.
- **API 33–34 (Android 13–14):** Requires runtime `POST_NOTIFICATIONS`, `READ_MEDIA_VIDEO`, `READ_MEDIA_IMAGES`, and typed foreground-service declarations.
- **API 35 (Android 15):** Current `compileSdk` / `targetSdk`. Bundled LiteRT native libraries are 16 KB page aligned.
- **API 36+ (Android 16+):** Primary stock daily-driver target (e.g. Moto G Play 2026 XT2615V). Verify foreground-service timeout behavior, floating bubble overlay, and CameraX lifecycle on physical hardware.

## 2. Fleet Reference Devices

| Device | Model / SoC | OS / ROM | Mode | Physical Device-Pass Status |
|---|---|---|---|---|
| Moto G Play 2026 | `XT2615V` (MediaTek Dimensity 6300) | Android 16 (API 36) | Stock (non-root) | Pending physical device pass |
| OnePlus 7T | `HD1905` (US unlocked) | Kali NetHunter ROM | Rooted (Magisk / optional LSPosed) | Pending physical device pass |
| Nexus 6 / Nexus 6P | `shamu` / `angler` | crDroid + Magisk | Rooted (watch thermals) | Pending physical device pass |

## 3. Running an On-Device Pass

1. Open VictorCam → **Device-pass self-test & diagnostics**.
2. Tap **Run all checks** to execute all 7 real subsystem probes:
   - Camera2 / CameraX lens enumeration & hardware level
   - MediaCodec H.264 (`video/avc`) & AAC (`audio/mp4a-latm`) hardware encoder probe
   - 64×64 Effects pipeline transform + `ImageReader` RGBA surface loopback
   - Cache writeability, free space, `com.victorious.cam.captures` FileProvider, and MediaStore readiness
   - Runtime & overlay permissions (`CAMERA`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `READ_MEDIA_*`, `SYSTEM_ALERT_WINDOW`)
   - Read-only Root indicator & KYC/banking safety gate verification (`HookGate`, `HookDenylist`, `KycSdkDetector`)
   - Stream-out private LAN IPv4 interface probe (`LanAddress`)
3. Review the **Compatibility matrix (this device)** card.
4. Select **Markdown**, **Plain Text**, or **JSON** and tap **Copy to clipboard** or **Share / Export**.
   - All exported reports pass through `DiagnosticRedactor`, which strips stream URLs/keys, bearer/GitHub tokens, password/secret key-value pairs, personal storage paths, and MAC addresses, and masks private IPv4 addresses to `a.b.x.x`.
