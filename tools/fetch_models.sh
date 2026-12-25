#!/usr/bin/env bash
# Downloads the RTMO-m multi-person pose model (OpenMMLab MMPose, Apache-2.0) used by
# Visual ID Mode and verifies that the extracted ONNX is present and non-trivial.
# Run from the project root:  bash tools/fetch_models.sh [dest-dir]
set -euo pipefail
DEST="${1:-app/src/main/assets/models}"
OUT="$DEST/rtmo_m_body7_640.onnx"
URL="https://download.openmmlab.com/mmpose/v1/projects/rtmo/onnx_sdk/rtmo-m_16xb16-600e_body7-640x640-39e78cc4_20231211.zip"
mkdir -p "$DEST"
if [ -f "$OUT" ] && [ "$(stat -c %s "$OUT")" -gt 10000000 ]; then
  echo "rtmo_m_body7_640.onnx already present ($(stat -c %s "$OUT") bytes, sha256 $(sha256sum "$OUT" | cut -d' ' -f1))"
  exit 0
fi
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
for i in 1 2 3; do
  if curl -fsSL --retry 2 -o "$TMP/rtmo.zip" "$URL"; then break; fi
  echo "download attempt $i failed"; sleep 4
done
unzip -q -o "$TMP/rtmo.zip" -d "$TMP/unpacked"
MODEL="$(find "$TMP/unpacked" -name 'end2end.onnx' | head -1)"
if [ -z "$MODEL" ]; then MODEL="$(find "$TMP/unpacked" -name '*.onnx' | head -1)"; fi
if [ -z "$MODEL" ]; then echo "::error::no ONNX model inside RTMO zip"; find "$TMP/unpacked" -type f; exit 1; fi
cp "$MODEL" "$OUT"
SIZE="$(stat -c %s "$OUT")"
if [ "$SIZE" -le 10000000 ]; then rm -f "$OUT"; echo "::error::RTMO model too small ($SIZE bytes)"; exit 1; fi
echo "rtmo_m_body7_640.onnx downloaded ($SIZE bytes, sha256 $(sha256sum "$OUT" | cut -d' ' -f1))"
