# Camera-intent path (stock Android, no root)

VictorCam registers for `IMAGE_CAPTURE`, `VIDEO_CAPTURE` and `STILL_IMAGE_CAMERA`. When an app asks the system to "take a photo" or "record a video" and the user picks VictorCam, `CaptureHandlerActivity` answers with the user's own content.

| Request | Answer options | What the caller gets |
|---|---|---|
| Photo, caller gave `EXTRA_OUTPUT` | Pick an image, or the current VictorCam feed frame | A JPEG written to `EXTRA_OUTPUT` (truncated first) |
| Photo, no `EXTRA_OUTPUT` | Same | A VictorCam `FileProvider` content Uri to a JPEG, a read grant, and an aspect-correct thumbnail in `data` |
| Video, caller gave `EXTRA_OUTPUT` | Pick a clip | The clip copied to `EXTRA_OUTPUT` |
| Video, no `EXTRA_OUTPUT` | Pick a clip | A VictorCam `FileProvider` content Uri to a copy of the clip, with a read grant |

Details:

- Stills are decoded with sampling (long edge at most 4096 px), turned upright from EXIF, then written as JPEG. Source EXIF, including location, is not carried over.
- "Use current VictorCam feed frame" is enabled only while a feed is running in VictorCam with real content (not the blank or placeholder frame). It answers still requests only.
- Copies run off the main thread. Result files live in `cache/captures/` and are pruned after 24 hours.
- The banner on this screen restates the rule: user-owned content only, not for fraud, KYC or biometric bypass, or impersonation.

Not yet verified on a device (ROADMAP C2).
