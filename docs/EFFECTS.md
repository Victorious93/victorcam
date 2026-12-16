# Effects engine

Victorious Framework · written 2026-12-15 from the code on branch feature/effects-engine. Labels: [Certain] read in the code or tested, [Likely] strong inference, [Guessing] assumption.

Streaming effects for the user's own feed: framing, colour and background. There is no face swap, no face reshaping and nothing aimed at liveness, biometric or identity checks. The disclosure banner, hook gate, denylist and KYC SDK gate are unchanged.

## Where it sits

```
source ──pushBitmap──▶ FramePipeline ──frameProcessor (EffectsProcessor)──▶ latest frame
                                                                    ├─▶ preview
                                                                    ├─▶ overlays (pushComposited, not re-processed)
                                                                    ├─▶ camera-intent capture (LiveFeed snapshot)
                                                                    └─▶ SharedFrameTransport / any stream-out
```

- `effects/FrameProcessor` is the pluggable stage: `process(input): Bitmap` returns the input or a new bitmap the caller owns. `FrameProcessorChain` runs several stages. Another source or a stream-out can call the same processor directly. [Certain]
- `FramePipeline.frameProcessor` is null by default; `EffectsController.attach(pipeline)` sets it. When set, the pipeline keeps the last raw frame so `reprocess()` can re-apply changed settings to a still image. [Certain]
- Overlays are drawn on the processed frame and stored with `pushComposited`, so a mirror never flips overlay text and zoom does not compound. [Certain]
- A processor that throws falls back to the unprocessed frame. [Certain]

## Stages (in order)

| Stage | What | How |
|---|---|---|
| Framing | Zoom 1–4×, pan within the zoomed area, rotate ±180° (optional fill so no empty corners), mirror left/right, flip | One affine matrix from `TransformMath.frameMatrix`, drawn with bitmap filtering |
| Background | Blur, solid colour (fleet dark, black, cyan, magenta, green screen, white) or a picked image (centre-cropped) behind the person | Person mask from the selfie segmenter, feathered (`MaskMath`), smoothed over time against flicker, applied with DST_IN; blur is a 2-pass box blur on a 1/4-size frame |
| Colour | Presets (Warm, Cool, Vivid, Fade, Mono, Noir, Sepia, Neon) with strength, plus brightness, contrast, saturation | One 4x5 colour matrix (`ColorMatrixMath`) via `ColorMatrixColorFilter` |
| LUT | A user-owned `.cube` 3D LUT with strength | `CubeLutParser` (LUT_3D_SIZE 2–65, DOMAIN_MIN/MAX), baked to a 64-level table (`LutTable`), one lookup per pixel |

Settings live in the Effects card on the main screen and are saved in SharedPreferences (`victorcam_effects`). The on/off switch turns the whole stage into a pass-through.

## Segmentation choice

| Option | Licence | APK impact | Notes | Picked |
|---|---|---|---|---|
| LiteRT 1.4.0 + MediaPipe Selfie Segmentation model | Apache 2.0 (runtime and model card) | Model 244 KB; native runtime ~4.3 MB arm64, ~2.9 MB armv7, ~6.8 MB x86, ~6.1 MB x86_64 (uncompressed .so in the AAR) | No network, no telemetry dependency, 16 KB page aligned (checked LOAD alignment 0x4000 on arm64) | Yes |
| ML Kit Selfie Segmentation 16.0.0-beta6 | ML Kit Terms of Service (not open source) | Google states about 4.5 MB | Pulls Firebase/datatransport logging; still beta | No |
| MediaPipe Tasks Vision 1.4.0 | Apache 2.0 | tasks-core AAR is ~35 MB (all ABIs) | Also pulls datatransport | No |

- Model: `app/src/main/assets/models/selfie_segmenter.tflite` (from storage.googleapis.com/mediapipe-models, 249,537 bytes, SHA-256 `191ac9529ae506ee0beefa6b2c945a172dab9d07d1e802a290a4e4038226658b`). The bundled bytes match Google's [published MediaPipe Selfie Segmentation asset](https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_segmenter/float16/latest/selfie_segmenter.tflite) exactly (2026-12-16). The [official model card](https://storage.googleapis.com/mediapipe-assets/Model%20Card%20MediaPipe%20Selfie%20Segmentation.pdf) identifies the 256×256 general model and Apache 2.0 license. Use stays limited to user-selected, ordinary streaming effects.
- Input 256x256 RGB floats in 0..1, output 256x256 person confidence. Checked on the box with the LiteRT Python runtime against MediaPipe test photos. [Certain]
- The model's last layer is a MediaPipe custom op (`Convolution2DTransposeBias`). LiteRT's XNNPACK delegate runs it; without XNNPACK the interpreter refuses the model (checked on the box). The Android segmenter keeps XNNPACK on. If loading still fails on a phone, background modes are skipped with a message and the other effects keep working. [Certain for the fallback, Likely that XNNPACK handles it on ARM phones]

## Limits

- Effects run on the CPU in software on each pushed bitmap. Frame time is shown in the card. Real phone frame rates are not measured. [Guessing: 20–60 ms per 1280x720 frame with background on a mid-range phone]
- Video file, looping clip and network sources render into the pipeline's SurfaceTexture, which nothing reads back into bitmaps yet, so those frames do not reach the bitmap path (preview, capture or effects). Effects apply to image, screen-region, multi-feed mix and any source that calls `pushBitmap`. This gap predates the effects engine. [Likely]
- `MultiFeedMixer` draws its own overlays before pushing, so with the mixer those overlays do go through framing (a mirror flips them). [Certain]
- 64-level LUT quantisation can show slight banding on smooth gradients. [Likely]
- Nothing here has run on a phone.

## Tests

`app/src/test/java/com/victorious/cam/effects/`: config clamping and codec, transform matrices (mirror, zoom, pan limits, rotation fill, inverse, cover crop), colour matrices, .cube parsing and LUT baking, mask feathering and smoothing, box blur, segmenter input packing, sample size, and Robolectric tests for the pipeline hook (processed once, overlays not re-processed, reprocess, fallback on error, chain recycling, missing segmenter and bad LUT reporting).
