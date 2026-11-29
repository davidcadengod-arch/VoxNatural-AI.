#!/usr/bin/env bash
set -euo pipefail
root="$PWD"
ndk="${ANDROID_HOME:?}/ndk/27.2.12479018"
test -f "$ndk/build/cmake/android.toolchain.cmake"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
revision=115deee8ecfbbacb1ab8a6137b62aac1f2f0724d
url="https://codeload.github.com/ggml-org/llama.cpp/tar.gz/$revision"
curl -fsSL --retry 3 "$url" -o "$work/source.tar.gz"
echo "3c7251a24a787a3d1e0417237f3ba7068ba6a64d5a25557ff4f8a1388b4efcbd  $work/source.tar.gz" | sha256sum -c -
mkdir "$work/source"
tar -xzf "$work/source.tar.gz" -C "$work/source" --strip-components=1
if ! command -v cmake >/dev/null; then
  export PATH="$ANDROID_HOME/cmake/3.22.1/bin:$PATH"
fi
cmake -S "$root/app/src/main/cpp/translation" -B "$work/build" -G Ninja \
  -DVOX_LLAMA_SOURCE="$work/source" -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=26 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
cmake --build "$work/build" --target voxtranslate -j2
"$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded "$work/build/libvoxtranslate.so"
install -D "$work/build/libvoxtranslate.so" "$root/app/src/main/jniLibs/arm64-v8a/libvoxtranslate.so"
install -D "$work/source/LICENSE" "$root/app/src/main/assets/licenses/llama.cpp-MIT.txt"
mkdir -p "$root/compliance/llama.cpp"
cp "$work/source/LICENSE" "$root/compliance/llama.cpp/"
printf '%s\n' "$url" > "$root/compliance/llama.cpp/SOURCE.txt"
sha256sum "$root/app/src/main/jniLibs/arm64-v8a/libvoxtranslate.so" > "$root/compliance/llama.cpp/binary-sha256.txt"
