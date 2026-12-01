#!/usr/bin/env bash
# Скачивает библиотеку sherpa-onnx и модель нейросетевого голоса, проверяя контрольные суммы.
set -euo pipefail
cd "$(dirname "$0")/.."
base=https://github.com/k2-fsa/sherpa-onnx/releases/download
model=sherpa-onnx-supertonic-3-tts-int8-2026-05-11
tmp=$(mktemp -d)

mkdir -p app/libs app/src/main/assets/tts
curl -fSL --retry 3 -o app/libs/sherpa-onnx.aar "$base/v1.13.8/sherpa-onnx-1.13.8.aar"
echo "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96  app/libs/sherpa-onnx.aar" | sha256sum -c
curl -fSL --retry 3 -o "$tmp/model.tar.bz2" "$base/tts-models/$model.tar.bz2"
echo "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427  $tmp/model.tar.bz2" | sha256sum -c
tar -xjf "$tmp/model.tar.bz2" -C "$tmp"
cp "$tmp/$model"/{*.onnx,*.bin,tts.json,LICENSE} app/src/main/assets/tts/
rm -rf "$tmp"
