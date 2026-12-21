# QA / Test-pattern mode

VictorCam is for privacy testing, streaming demos, and user-owned content only.

The QA test pattern is a synthetic feed source (`FeedSourceKind.TEST_PATTERN`, id `test_pattern`) that
generates diagnostic frames on the phone, so you can check frame rate, dropped frames, scaling,
rotation, mirroring and A/V sync in any app or PC tool that receives the VictorCam feed. Open it
from the **QA test pattern** button on the main screen, or pick **QA test pattern** in the main
source list.

## Patterns

| Pattern | What it shows |
|---|---|
| SMPTE colour bars | Standard 75% bars, reverse castellations, -I / white / +Q, and PLUGE (-4% / black / +4%) for colour and black-level checks. |
| Moving grid & bounce | Scrolling checkerboard, alignment grid, 90% / 80% safe-area boxes, an aspect-ratio circle, and a bouncing cyan/magenta target. Stutter or dropped frames show up as jumps in the target. |
| Orientation & mirror | TOP / BOTTOM / LEFT / RIGHT arrows, asymmetric "VICTORCAM" text, a chiral "F", a right-side marker and colour-coded corners, so rotation or mirroring bugs stand out. |
| A/V sync clap | A white flash at the start of every 1 s or 2 s period, a sweep hand, a progress bar and a sync index. With the beep enabled, a short 1 kHz pulse plays on the same frame. |

## Options

- Resolution: 480p (854x480), 720p (1280x720), 1080p (1920x1080), all 16:9.
- Target FPS: 15, 24, 30, 60.
- HUD overlays: frame counter, wall-clock timestamp (UTC plus epoch ms), measured FPS against the target, resolution and aspect ratio.
- Custom label: up to 32 printable characters, e.g. a device or test-case tag.
- Settings persist in app-private preferences and apply live while the pattern is running.

## How it works

- `TestPatternRenderer` draws into a plain ARGB `IntArray` with a built-in 5x7 bitmap font, so the
  same settings and frame index always give identical pixels, and the renderer is unit-tested on the JVM.
- `TestPatternFeedSource` implements `FeedSource` and `PausableFeedSource`. It paces frames against
  absolute deadlines (`deadlineNanos`) and pushes each frame with `FramePipeline.pushBitmap`, so
  effects, overlays, live capture, camera-intent output, stream-out and the MJPEG preview all see it.
- The beep is generated with the audio mixer's `TestToneGenerator` (1 kHz, 80 ms, faded). It plays on
  the phone speaker through `AudioTrack`. If the audio mixer engine is already running at 44.1 kHz
  stereo, the beep is also sent to the mixer's clip channel in 20 ms blocks, so it reaches stream-out
  and live capture audio.

## Limits

- Not yet tested on a physical phone.
- The flash and beep line up at the source. Downstream latency in the receiving app or encoder is what
  a sync check measures.
- Measured FPS is the rate at which VictorCam produces frames, not the rate the receiving app displays.
- No new permissions and no new dependencies.
