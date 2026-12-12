#!/usr/bin/env bash
set -euo pipefail

base=https://github.com/dscripka/openWakeWord/releases/download/v0.5.1
dest=app/src/main/assets/models

mkdir -p "$dest/words"

for f in melspectrogram embedding_model; do
  curl -fsSL --retry 3 -o "$dest/$f.onnx" "$base/$f.onnx"
done

for f in alexa_v0.1 hey_mycroft_v0.1 hey_jarvis_v0.1 hey_rhasspy_v0.1 timer_v0.1 weather_v0.1; do
  curl -fsSL --retry 3 -o "$dest/words/$f.onnx" "$base/$f.onnx"
done

if compgen -G "custom_models/*.onnx" > /dev/null; then
  cp custom_models/*.onnx "$dest/words/"
fi

ls -l "$dest" "$dest/words"
