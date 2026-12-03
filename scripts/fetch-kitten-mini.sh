#!/usr/bin/env bash
set -euo pipefail
dst="${1:?Pass an output directory}"
mkdir -p "$dst"
revision=8e89ae2a718ee4bb893c67d67657e520e6112faf
origin="https://huggingface.co/KittenML/kitten-tts-2-mini/resolve/$revision"
while read -r digest name; do
 curl -fsSL --retry 3 "$origin/$name" -o "$dst/$name"
 (cd "$dst" && printf '%s  %s\n' "$digest" "$name" | sha256sum -c -)
done <<'SUMS'
fb960637bf495a6cd363044ca4fb5d358cb7eba7fb3eb233c1914455f64e72fa config.json
b007200ac2a7973ac25c509f8346815076b9d9f33758cb0bfe4de99e2f58f851 vocab.json
3de943ddab5eeced04a42c732d39152802df01fd94f194181a7bc5bd60d52c3b voices_es.npz
fa821c1cdd8f7fbfdbd5d1cae0a767673871d62696b85af7db059a9bd26b42d2 kitten_tts_2_mini.onnx
1b81e037d2381934d1c3d13dd63b5cbf7243cf78273d4135b5aa7288ff93d2a8 kitten_tts_2_mini_int4.onnx
SUMS
