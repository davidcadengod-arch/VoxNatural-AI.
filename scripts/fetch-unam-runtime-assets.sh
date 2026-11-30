#!/usr/bin/env bash
set -euo pipefail

mkdir -p app/libs app/src/main/assets/kokoro
curl -fL --retry 3 https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.1/sherpa-onnx-2.0.1.aar -o app/libs/sherpa.aar
echo "a8d09d1d32f3eb8520482c6d3d43fae674681c5b050385967c70a3c2c9bf0ee7  app/libs/sherpa.aar" | sha256sum -c -
curl -fL --retry 3 https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_0.tar.bz2 -o /tmp/kokoro.tar.bz2
echo "60703707bc05ccd48d60e1eb723f38b07d6e474795a0b6a588d7220400e0f7a4  /tmp/kokoro.tar.bz2" | sha256sum -c -
tar -xjf /tmp/kokoro.tar.bz2 -C /tmp
cp /tmp/kokoro-multi-lang-v1_0/{model.onnx,voices.bin,tokens.txt} app/src/main/assets/kokoro/
cp /tmp/kokoro-multi-lang-v1_0/{LICENSE,README.md} app/src/main/assets/kokoro/
mkdir -p app/src/main/assets/piper
curl -fL --retry 3 https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_ES-davefx-medium.tar.bz2 -o /tmp/piper.tar.bz2
echo "a3f6beb54a9cb893279f72978a22f807a4d9fc9c7848157b524d5cc7b7f58b22  /tmp/piper.tar.bz2" | sha256sum -c -
tar -xjf /tmp/piper.tar.bz2 -C /tmp
P=/tmp/vits-piper-es_ES-davefx-medium
cp "$P/es_ES-davefx-medium.onnx" app/src/main/assets/piper/model.onnx
cp "$P"/{tokens.txt,MODEL_CARD} app/src/main/assets/piper/
mkdir -p app/src/main/assets/supertonic
curl -fL --retry 3 https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2 -o /tmp/supertonic.tar.bz2
echo "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427  /tmp/supertonic.tar.bz2" | sha256sum -c -
tar -xjf /tmp/supertonic.tar.bz2 -C /tmp
S=/tmp/sherpa-onnx-supertonic-3-tts-int8-2026-05-11
cp "$S"/{duration_predictor.int8.onnx,text_encoder.int8.onnx,vector_estimator.int8.onnx,vocoder.int8.onnx,tts.json,unicode_indexer.bin,voice.bin} app/src/main/assets/supertonic/
curl -fL --retry 3 https://huggingface.co/Supertone/supertonic-3/resolve/3cadd1ee6394adea1bd021217a0e650ede09a323/LICENSE -o app/src/main/assets/supertonic/LICENSE
echo "0d944a9110fed9a9602d60e0423a272903e7bd21ab060490774efc77c2275e9f  app/src/main/assets/supertonic/LICENSE" | sha256sum -c -
