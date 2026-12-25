Visual ID pose model used by CARE (not stored in the source ZIP; the GitHub build downloads it).
  rtmo_m_body7_640.onnx   RTMO-m multi-person pose estimation, 640x640, COCO-17 body keypoints
Source: OpenMMLab MMPose RTMO model zoo (body7 training set), Apache-2.0.
  https://download.openmmlab.com/mmpose/v1/projects/rtmo/onnx_sdk/rtmo-m_16xb16-600e_body7-640x640-39e78cc4_20231211.zip
Offline use: run `bash tools/fetch_models.sh` once before building; the model is then bundled
in the APK and no network is needed during play. CARE discards the model's five head points
and uses only body keypoints plus chest/leg clothing appearance.
