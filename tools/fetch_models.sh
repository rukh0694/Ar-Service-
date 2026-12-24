#!/usr/bin/env bash
# Downloads the two face models used by Face Identity Mode from the official OpenCV Zoo (pinned commit) and
# verifies size and SHA-256. Run from the project root:  bash tools/fetch_models.sh
set -euo pipefail
DEST="${1:-app/src/main/assets/models}"
REF=48b10fa505aeb51fbd127fc60a5c660040e823b7
mkdir -p "$DEST"
fetch() {
  local name="$1" dir="$2" sha="$3" size="$4" out="$DEST/$1"
  if [ -f "$out" ] && [ "$(sha256sum "$out" | cut -d' ' -f1)" = "$sha" ]; then echo "$name already present and verified"; return 0; fi
  for i in 1 2 3; do
    if curl -fsSL --retry 2 -o "$out" "https://github.com/opencv/opencv_zoo/raw/$REF/models/$dir/$name"; then break; fi
    echo "download attempt $i failed"; sleep 4
  done
  local got; got=$(sha256sum "$out" | cut -d' ' -f1)
  local sz; sz=$(stat -c %s "$out")
  if [ "$got" != "$sha" ] || [ "$sz" != "$size" ]; then rm -f "$out"; echo "::error::$name failed verification (sha256 $got, size $sz)"; exit 1; fi
  echo "$name downloaded and verified ($sz bytes)"
}
fetch face_detection_yunet_2023mar.onnx face_detection_yunet 8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4 232589
fetch face_recognition_sface_2021dec.onnx face_recognition_sface 0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79 38696353
