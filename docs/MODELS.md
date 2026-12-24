# Face models: source, licence, size, compatibility

Face Identity Mode uses two small neural networks that run **entirely on the phone** through OpenCV's DNN module
(`FaceDetectorYN` and `FaceRecognizerSF`, already part of the OpenCV 4.9.0 package this app uses). No cloud service,
no paid API, no extra native library.

| | Detector | Recogniser (embedding) |
|---|---|---|
| Model | YuNet `face_detection_yunet_2023mar.onnx` | SFace `face_recognition_sface_2021dec.onnx` |
| What it does | Finds faces and 5 landmarks | Turns an aligned face into a 128-number embedding |
| Architecture | YuNet (libfacedetection) | MobileFaceNet instance trained with the SFace loss (Zhong et al., arXiv 2205.12010) |
| Licence | **MIT** (Shiqi Yu) | **Apache-2.0** (OpenCV Zoo) |
| Size | 232,589 bytes | 38,696,353 bytes (about 37 MB; this is why the APK grows by about 37 MB) |
| SHA-256 | `8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4` | `0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79` |
| Needs OpenCV | 4.8.0 or newer | 4.5.4 or newer |
| Source | https://github.com/opencv/opencv_zoo, commit `48b10fa505aeb51fbd127fc60a5c660040e823b7`, `models/face_detection_yunet/` | same repository and commit, `models/face_recognition_sface/` |

Licence texts are bundled in the APK (`assets/models/LICENSE_*.txt`) and in this repository.

## Why not MobileFaceNet as TFLite?
The request named MobileFaceNet/TFLite as an example. SFace **is** a MobileFaceNet model; using its ONNX file through
OpenCV avoids adding TensorFlow Lite (another dependency and native library) to a project that must build reliably from a phone,
and both the detector and the recogniser come from one documented, licensed source. TFLite is not used.

## Are the models in the source ZIP? **No. Here is exactly why and what the build does instead.**
The two files are stored in the OpenCV Zoo with Git LFS. In the environment that prepared this ZIP, the LFS download host was unreachable
and GitHub's API was rate-limited, so the binaries could not be fetched. In addition, the SFace model is 38,696,353 bytes, which is **larger than the 25 MB file limit of GitHub's phone/web upload**,
so a ZIP containing it could not be uploaded from a phone browser.

What the build does:
1. `tools/fetch_models.sh` (pinned to OpenCV Zoo commit `48b10fa505aeb51fbd127fc60a5c660040e823b7`) downloads both files **on the GitHub runner** and verifies size and SHA-256.
2. The workflow step **"Face models"** is **fatal by default**: if the files are missing or fail verification the build FAILS with an error annotation and a "Face models: MISSING" entry in the run summary.
   Only a manual run with `allow_missing_face_models = true` can build without them, and that is announced with a warning and in the summary (`Face models inside APK: NO`).
3. After the build, the run summary states whether the APK actually contains the SFace model.
4. The app verifies SHA-256 again when it first copies a model to private storage, refuses a mismatched file, and the in-app Device Check reports "Face models not bundled" when they are absent.

Because the face user interface is hidden for this milestone, the models are not needed for gameplay; they are kept so the face system can be switched on later.

## What is NOT known about these models
* Their accuracy on **your** phones, cameras, lighting and distances has not been measured. Thresholds in `FaceConfig` are conservative defaults.
* Accuracy differs between people and groups, and under masks, glasses, sunlight and motion blur. Treat results as fallible; never use this for anything beyond a game.
* The training data of the SFace model is described only in the model authors' paper; review it yourself if provenance matters to you.
* Recognition range depends on the camera resolution used for analysis and must be measured (see `PHONE_TEST_PLAN.md`).
