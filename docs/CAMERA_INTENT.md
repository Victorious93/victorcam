# Camera-intent path (stock Android, no root)

VictorCam registers for `IMAGE_CAPTURE`, `VIDEO_CAPTURE` and `STILL_IMAGE_CAMERA`. When an app asks the system to "take a photo" or "record a video" and the user picks VictorCam, `CaptureHandlerActivity` answers with the user's own content.

| Request | Answer options | What the caller gets |
|---|---|---|
| Photo, caller gave `EXTRA_OUTPUT` | Pick an image, or the current VictorCam feed frame | A JPEG written to `EXTRA_OUTPUT` (truncated first) |
| Photo, no `EXTRA_OUTPUT` | Same | A VictorCam `FileProvider` content Uri to a JPEG, a read grant, and an aspect-correct thumbnail in `data` |
| Video, caller gave `EXTRA_OUTPUT` | Pick a clip | The clip copied to `EXTRA_OUTPUT` |
| Video, no `EXTRA_OUTPUT` | Pick a clip | A VictorCam `FileProvider` content Uri to a copy of the clip, with a read grant |
| Video, live feed running | "Record N s from the current VictorCam feed" | A new H.264 MP4 (no audio unless a soundtrack is added) recorded from the feed, delivered the same two ways as a picked clip |

Details:

- Stills are decoded with sampling (long edge at most 4096 px), turned upright from EXIF, then written as JPEG. Source EXIF, including location, is not carried over.
- "Use current VictorCam feed frame" is enabled only while a feed is running in VictorCam with real content (not the blank or placeholder frame). For stills it returns one frame.
- Copies run off the main thread. Result files live in `cache/captures/` and are pruned after 24 hours.
- The banner on this screen restates the rule: user-owned content only, not for fraud, KYC or biometric bypass, or impersonation.

## Recording a clip from the live feed

- Length is the caller's `EXTRA_DURATION_LIMIT` (seconds) if given, else 10 s, always clamped to 1–120 s. `EXTRA_SIZE_LIMIT` (bytes) is honoured: recording stops once the file reaches it, after at least one frame.
- A **Stop and use the clip so far** button ends it early. The screen stays on while recording. Leaving the screen ends the clip.
- Frames are pulled from the live feed at 30 fps (no catch-up bursts if the encoder is slow) and encoded by `FeedRecorder` at up to 1280 px on the long edge, rounded to even sizes as H.264 needs.
- If the feed is lost for 2 s the clip ends; with no frames recorded the request fails with a message instead of returning an empty file.
- **Soundtrack (optional).** Clips have no sound by default. On a video request you can add an audio file you own with "Add soundtrack". It must be **AAC** (for example .m4a); MP3, Opus and the like are refused with a message, because VictorCam copies the audio into the MP4 without re-encoding. The audio loops if it is shorter than the clip and is cut at the clip's end; it is checked when you pick it, and a failed merge returns an error rather than a silent clip. This is the recorded-clip path only. Making VictorCam the system microphone for other apps is the root path in `docs/VIRTUAL_MIC.md`.
- `EXTRA_VIDEO_QUALITY` is ignored.

Not yet verified on a device (ROADMAP C2).
