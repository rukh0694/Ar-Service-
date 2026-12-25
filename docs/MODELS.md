# Visual ID model: RTMO-m multi-person pose estimation

CARE Visual ID uses one neural network, run entirely on the phone:

| | RTMO-m |
|---|---|
| File in APK | `assets/models/rtmo_m_body7_640.onnx` (`rtmo_m_body7_640.onnx`) |
| What it does | One-stage multi-person human detection + COCO-17 body keypoints |
| Input | 640x640 letterboxed BGR frame, pad value 114, pixels 0..255 |
| Output | Person boxes with scores and 17 keypoints per person |
| Training set | OpenMMLab "body7" combined dataset |
| Published accuracy | 72.6% AP on COCO val2017 (OpenMMLab model zoo; not a CARE phone measurement) |
| Licence | Apache-2.0 (OpenMMLab MMPose) |
| Runtime | ONNX Runtime Android 1.19.2, NNAPI when offered with CPU fallback |
| Source | https://download.openmmlab.com/mmpose/v1/projects/rtmo/onnx_sdk/rtmo-m_16xb16-600e_body7-640x640-39e78cc4_20231211.zip |

The Apache-2.0 licence text is bundled at `assets/models/LICENSE_RTMO_Apache-2.0.txt`.

## Why RTMO-m
- It detects multiple people and body keypoints in one pass, with no separate person detector.
- It works from front, side and back views because it estimates the body, not a face.
- CARE discards the model's five head points and uses only shoulders, elbows, wrists, hips,
  knees and ankles, plus a head position derived from the shoulders.
- Storage was explicitly not the limiting factor for this milestone, so the medium model was
  chosen over smaller/weaker pose models. Its cost on Realme C61 / vivo Y03 must still be
  measured; no FPS, RAM, battery or thermal figure is claimed yet.

## Offline availability
The model binary is not committed as text source. `tools/fetch_models.sh` downloads the official
OpenMMLab zip during the GitHub build (or locally before an offline build), extracts
`end2end.onnx`, saves it as `rtmo_m_body7_640.onnx`, checks it is non-trivial and prints its
SHA-256. Once bundled in the APK, Visual ID needs no network during play.

## What is not known yet
Detection accuracy, matching accuracy, false-identity rate, latency, FPS, RAM, CPU/GPU use,
battery and heat on Realme C61 and vivo Y03 are unmeasured. See `docs/PHONE_TEST_PLAN_O.md`.
