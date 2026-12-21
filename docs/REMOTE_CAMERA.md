# Phone-to-Phone Remote Camera

Use two Android phones running VictorCam together: **Phone A (Host)** shares its live camera, and **Phone B (Receiver)** pulls that camera into VictorCam's `FramePipeline` as a normal feed source (preview, effects engine, capture intents, live controller, or stream-out).

> **Consent & Scope:** VictorCam is for privacy testing, streaming demos, and user-owned content only. Hosting never starts silently — Phone A requires an explicit tap to start, uses a per-session random token (never saved to disk or logged), and displays both a persistent foreground notification with a Stop action and a neon **"REMOTE CAMERA ACTIVE"** banner on screen.

---

## Mode 1: Same Wi-Fi LAN (Direct)

1. Connect **Phone A** and **Phone B** to the same Wi-Fi network (or hotspot / USB tether).
2. On **Phone A**, open **Remote Phone Camera → Host (Share Camera)**, select **Direct (Wi-Fi / Mesh)**, pick the Wi-Fi IP, and tap **Start Hosting Camera**.
3. On **Phone B**, open **Remote Phone Camera → Receive (Remote Phone)**, paste (or scan) the `victorcam://pair?...` pairing code, and tap **Connect to Remote Phone**.
4. Use **Flip Lens**, **Torch**, and **480p / 720p / 1080p** buttons on Phone B to control Phone A's camera remotely.

## Mode 2: Victorious Mesh / Tailscale / WireGuard (Direct across networks)

1. Ensure both phones are connected to your **Victorious Mesh** (Tailscale `100.64.0.0/10` or WireGuard `wg0`/`tun0`).
2. On **Phone A**, select the **Victorious Mesh / VPN** IP candidate (ranked first automatically) and tap **Start Hosting Camera**.
3. Pair **Phone B** using the QR code or pairing URI. Because the mesh routes directly between the two phones, both live video and bidirectional controls (lens, torch, quality) work across separate cellular networks with no relay server.

## Mode 3: Separate Cellular Networks via Relay URL (e.g. MediaMTX on Ubuntu PC)

When the two phones cannot reach each other directly, use a lightweight relay such as [MediaMTX](https://github.com/bluenviron/mediamtx) on your Ubuntu PC:

1. Start MediaMTX on your PC (default ports: RTSP `8554`, SRT `8890`, RTMP `1935`).
2. On **Phone A**, switch to **Relay URL (Cell / PC)** and enter your push URL:
   - **SRT example:** `srt://<pc-ip>:8890?streamid=publish:live/victorcam`
   - **RTSP example:** `rtsp://<pc-ip>:8554/live/victorcam`
3. VictorCam auto-suggests the matching pull URL for Phone B (e.g. `streamid=read:live/victorcam`). Tap **Start Hosting Camera**.
4. Copy or scan the generated pairing code onto **Phone B** and tap **Connect**.
   - *Note:* Relay mode is one-way video receive; remote lens/torch controls require Direct mode (Wi-Fi or Victorious Mesh).

---

## Protocol & Security Summary

- **Pairing payload:** `victorcam://pair?v=1&m=direct|relay&h=<host>&p=<port>&t=<token>&e=<expiryMs>[&r=<relayPullUrl>][&n=<label>]`
- **Session token:** 192-bit `SecureRandom` URL-safe Base64 token, 30-minute expiry, constant-time comparison (`X-VictorCam-Token` header), held in RAM only.
- **Endpoints (Direct mode):**
  - `GET /stream.mjpg` — Multipart MJPEG feed (`boundary=victorcamremote`)
  - `GET /snapshot.jpg` — Single JPEG frame
  - `GET /status` — JSON telemetry (lens, torch, resolution, fps, battery %, peer count)
  - `POST /control` — JSON remote commands (`switch_lens`, `toggle_torch`, `set_profile`, `status`)
- **Device verification:** Unit-tested on JVM; physical two-phone hardware pass is tracked under `C2` in `ROADMAP.md`.
