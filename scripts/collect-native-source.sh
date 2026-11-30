#!/usr/bin/env bash
set -euo pipefail

runtime=${1:?Expected Sherpa version}
out=${2:?Expected output directory}
mkdir -p "$out"
cd "$out"

fetch() {
  local url=$1 name=$2 sha=$3
  curl -fL --retry 3 "$url" -o "$name"
  printf '%s  %s\n' "$sha" "$name" | sha256sum -c -
  printf '%s  %s\n' "$sha" "$name" >> SHA256SUMS
  printf '%s  %s\n' "$name" "$url" >> SOURCES.txt
}

: > SHA256SUMS
: > SOURCES.txt
case "$runtime" in
  1.13.8)
    fetch https://github.com/k2-fsa/sherpa-onnx/archive/11afbd009a7f8c08f4bcf2fc1b265d0df4670fbf.tar.gz \
      sherpa-1.13.8.tar.gz 0a8db6c55dd318f4a688faba85f7760b99a6c92e8ef8864479d418531bee1ac2
    fetch https://github.com/csukuangfj/espeak-ng/archive/ed530aa113046142eb5115cf2fc9157854d0ffe1.zip \
      espeak-ng.zip e4e262cbe34f7fe21f91f1ba3397f2728e1f30eafbae7853f2b753a9ed13f0dd
    fetch https://github.com/csukuangfj/piper-phonemize/archive/f3ff95afc03640bc1399e113e83361192a2fafb4.zip \
      piper-phonemize.zip d9cca4e2bdc7d6dd8dffb96a4668283dbd3f77a9c194a3e530c1e8eba9406a5d
    ;;
  2.0.1)
    fetch https://github.com/k2-fsa/sherpa-onnx/archive/af2d8d81dbfa61c4cea4c568da78f3982edca005.tar.gz \
      sherpa-2.0.1.tar.gz afcafe3c34bc2f15a363ad791fa1644a69bf0977a58c1b4f617468976c2faeb5
    fetch https://github.com/pkufool/simple-sentencepiece/archive/refs/tags/v0.7.tar.gz \
      simple-sentencepiece-0.7.tar.gz 1748a822060a35baa9f6609f84efc8eb54dc0e74b9ece3d82367b7119fdc75af
    fetch https://github.com/csukuangfj/kaldi-native-fbank/archive/refs/tags/v1.22.4.tar.gz \
      kaldi-native-fbank-1.22.4.tar.gz 257fea639585ca6ee00860493bb9d7ab32488b8a5407ffe434c1f361ea545fae
    fetch https://github.com/k2-fsa/kaldi-decoder/archive/refs/tags/v0.3.0.tar.gz \
      kaldi-decoder-0.3.0.tar.gz b9f34cfb4fd3b1344100eead79ef4d37aa15962274b9e3056de345021f76a1b0
    fetch https://github.com/k2-fsa/kaldifst/archive/refs/tags/v1.8.0.tar.gz \
      kaldifst-1.8.0.tar.gz 3f247b7e5a2409071202f5e2bc6200060f66728c0a3443c03923ad2723e040b3
    fetch https://github.com/csukuangfj/openfst/archive/refs/tags/v1.8.5-2026-04-10.tar.gz \
      openfst-1.8.5-2026-04-10.tar.gz c3549940384cbe4fa9f18c2bcfb1bfbd0a80492fd1b0bfa27433cee395a6a199
    fetch https://github.com/csukuangfj/hclust-cpp/archive/refs/tags/2026-02-25.tar.gz \
      hclust-cpp-2026-02-25.tar.gz 8f14e024c709d73afb40ae69cb22de4b73dba67cbce40f2e518813da8139ab56
    fetch https://github.com/nlohmann/json/archive/refs/tags/v3.12.0.tar.gz \
      nlohmann-json-3.12.0.tar.gz 4b92eb0c06d10683f7447ce9406cb97cd4b453be18d7279320f7b2f025c10187
    fetch https://github.com/JuliaStrings/utf8proc/archive/refs/tags/v2.12.0.tar.gz \
      utf8proc-2.12.0.tar.gz f564011d38b2888d583d510b08e69ffa15aa117155db1b9b49ef1dfe1fa25111
    fetch https://huggingface.co/csukuangfj/kaldi-hmm-gmm-cmake-deps/resolve/main/eigen-3.4.0.tar.gz \
      eigen-3.4.0.tar.gz 8586084f71f9bde545ee7fa6d00288b264a2b7ac3607b974e54d13e7162c1c72
    fetch https://github.com/mborgerding/kissfft/archive/febd4caeed32e33ad8b2e0bb5ea77542c40f18ec.zip \
      kissfft-febd4cae.zip 497103e664168ebe39580b757adbe616f6cf85a16572af581ca7bc42d0ab13fd
    ;;
  *)
    echo "Unsupported Sherpa version: $runtime" >&2
    exit 2
    ;;
esac

cat > README.txt <<'NOTICE'
These snapshots match the source pins in Sherpa's build definitions.
A byte-for-byte reproduction of the prebuilt AAR was not performed.
Consult THIRD_PARTY_NOTICES.md for unresolved dependencies and obligations.
NOTICE
