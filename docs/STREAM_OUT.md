# Stream out: push the VictorCam feed to OBS, a server or a PC

Victorious Framework · added in the stream-out PR. Labels: [Certain] read in the code or tested, [Likely] strong inference, [Guessing] assumption.

VictorCam can **send** its live feed (whatever source is running, after overlays) over the network:

| Output | How | Status |
|---|---|---|
| RTMP / RTMPS push | RootEncoder `GenericStream` | [Certain] code and URL checks; [Likely] works on device (not yet device-tested) |
| SRT push (caller) | RootEncoder SRT client, real SRT handshake, optional AES passphrase | same as above |
| RTSP / RTSPS push (ANNOUNCE/RECORD to a server such as MediaMTX) | RootEncoder | same as above |
| Local preview over Wi-Fi | Built-in MJPEG HTTP server (`/`, `/stream.mjpg`, `/snapshot.jpg`) with a per-session key | [Certain] server tested end to end on the JVM; Android JPEG glue not device-tested |

Use only content you own or have rights to. Not for fraud, KYC or biometric bypass, or impersonation. The in-app panel repeats this.

## In the app

Main screen > **Stream out (RTMP / SRT)** card:

1. Start a feed source as usual.
2. Paste a stream URL (hidden by default because RTMP stream keys and SRT passphrases are secrets; it is kept in memory only, never saved).
3. Pick a quality: 480p30 (1.5 Mbps), 720p30 (3 Mbps, default), 720p60 (4.5 Mbps), 1080p30 (6 Mbps).
4. Optional: **Send microphone audio** (asks for the mic permission). Otherwise the stream is video only.
5. **Reconnect automatically** (on by default): back-off 1, 2, 4, 8, 16, then 30 s, up to 10 retries. A rejected stream key or password never retries.
6. **Start streaming**. A notification with a Stop action stays up while streaming or while the preview is on.

If no source is live, viewers see a "waiting for a live feed" card instead of a frozen frame.

### Accepted URLs

```
rtmp://HOST[:1935]/APP/STREAMKEY        rtmps://HOST[:443]/APP/STREAMKEY
srt://HOST:PORT[?streamid=..&latency=MS&passphrase=10-79 chars&pbkeylen=16|24|32]
rtsp://[user:pass@]HOST[:554]/PATH      rtsps://HOST[:322]/PATH
```

VictorCam is always the SRT **caller**, so the PC side must be the **listener**; `mode=listener` in the phone URL is refused with that explanation. The screen and logs show the URL with the stream key, password and passphrase masked.

### Local preview (no PC software needed)

Turn on **Local preview over Wi-Fi (MJPEG)**. The card shows a link like `http://192.168.1.9:8080/?k=3f9c…`. Open it in a browser or VLC, or add it to OBS (Browser Source with the page link, or Media Source with the MJPEG link and Input Format `mpjpeg`). The listener binds only to the selected private Wi-Fi, Ethernet, or tether address. If none is available, preview stays off. The link contains a per-session key and both the key and video travel over unencrypted HTTP. Use only a trusted private network; never forward the port or share the link publicly. Up to 4 viewers, about 15 fps, long edge 960 px. It is a preview, not a low-latency production feed: use SRT for that.

## PC helper

`scripts/victorcam-receive.sh` (Linux, macOS) and `scripts/victorcam-receive.ps1` (Windows) set up the receiving side with ffmpeg. They print the exact URL to type into VictorCam.

| Goal | Linux / macOS | Windows |
|---|---|---|
| OBS settings (default) | `scripts/victorcam-receive.sh srt` | `.\scripts\victorcam-receive.ps1 -Mode srt` |
| Watch in ffplay | `... srt --play` | `... -Mode srt -Play` |
| Record to a file | `... rtmp --record demo.mkv` | `... -Mode rtmp -Record demo.mkv` |
| Linux virtual webcam | `sudo modprobe v4l2loopback video_nr=10 card_label=VictorCam exclusive_caps=1` then `... srt --v4l2 /dev/video10` | use OBS Virtual Camera |
| Pull the phone's preview | `... mjpeg --url 'http://PHONE:8080/stream.mjpg?k=…' --play` | `... -Mode mjpeg -Url '…' -Play` |
| One server for RTMP, SRT and RTSP | `... mediamtx` (needs [MediaMTX](https://github.com/bluenviron/mediamtx), MIT, installed by you) | `-Mode mediamtx` |

### Fastest OBS path (any OS, no helper running)

OBS > Sources > + > **Media Source** > untick *Local File* > Input `srt://0.0.0.0:9000?mode=listener&latency=120000` (latency is in microseconds for ffmpeg/OBS). In VictorCam enter `srt://<PC-IP>:9000`. Then OBS > **Start Virtual Camera** makes it a webcam for Zoom, Meet or Teams. OBS cannot listen for RTMP by itself; use SRT, the helper, or MediaMTX for RTMP.

Allow the port in the PC firewall (private networks only).

### What was tested

- [Certain] On the build box, `victorcam-receive.sh srt --record` and `victorcam-receive.sh rtmp --record` each received a 4 s 1280x720 H.264 test stream from an ffmpeg sender (120 of 120 frames). `shellcheck` passes.
- [Certain] The PowerShell helper has not been run (no Windows on the build box).
- [Certain] Nothing in this feature has run on a phone yet.

## Code map

`app/src/main/java/com/victorious/cam/streamout/`

| File | Role | Tests |
|---|---|---|
| `StreamTarget.kt` | URL parsing, defaults, SRT option split, secret masking | `StreamTargetParserTest` |
| `StreamOutSettings.kt` | Quality presets, clamping, bitrate rule of thumb | `StreamOutSettingsTest` |
| `StreamSession.kt` | Pure state machine and reconnect back-off | `StreamSessionTest` |
| `FrameFit.kt` | Letterbox and preview scaling math | `FrameFitTest` |
| `preview/MjpegProtocol.kt`, `preview/MjpegPreviewServer.kt` | Local MJPEG HTTP server with session key | `MjpegProtocolTest`, `MjpegPreviewServerTest` (real loopback sockets) |
| `preview/LanAddress.kt` | Picks the Wi-Fi / tether address to show | `LanAddressTest` |
| `LiveFeedVideoSource.kt` | RootEncoder video source drawing `LiveFeed` frames into the encoder surface | device only |
| `LiveFeedJpeg.kt` | JPEG frames for the preview | device only |
| `StreamOutController.kt` | Owns `GenericStream` and the preview server, runs the state machine's effects | device only |
| `StreamOutService.kt` | Foreground service (`dataSync`, plus `microphone` when mic audio is on) with Stop action | device only |
| `StreamOutPanel.kt` | Compose card on the main screen | device only |

The feed is read through the process-wide `LiveFeed` registry, so stream-out does not touch `FramePipeline` or the sources. The only shared-file edits are one line in `MainScreen`, strings, the manifest service and permissions, the dependency and the JitPack repository (limited to the RootEncoder group).

## Library and license

[RootEncoder](https://github.com/pedroSG94/RootEncoder) by Pedro Sánchez (pedroSG94), **Apache License 2.0**, version 2.6.1 from JitPack. 2.6.1 is the newest release built with Kotlin 2.1 metadata, which this project's Kotlin 2.0.21 compiler can read; newer releases need Kotlin 2.2+ (follow-up). Attribution is in [NOTICE](../NOTICE).

## Known limits and follow-ups

- Not device-tested (ROADMAP C2 covers it).
- Each encoded frame copies the latest pipeline bitmap; fine for 720p30, may be heavy at 1080p60 on older phones. A GL texture path would avoid the copy.
- Streaming keeps running while the activity is alive; the main screen owns the feed pipeline, so closing the app ends the feed (the stream then shows the waiting card).
- No adaptive bitrate yet (RootEncoder's bitrate adapter can be wired to `onNewBitrate`).
- Stream URL is not saved between launches (deliberate: secrets). Encrypted saved destinations are a follow-up.
- Phone-side SRT listener and RTSP server modes are not offered (RootEncoder is caller/push only); the RTSP-Server add-on (Apache-2.0) could add `rtsp://phone:8554` pull later.
- WHIP/WebRTC (newer RootEncoder releases add a client) and NDI output are not wired.
