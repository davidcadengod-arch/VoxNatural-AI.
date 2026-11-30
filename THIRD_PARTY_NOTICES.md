# Third-party inventory for Beta 3

This APK is an internal verification build. Distribution approval is pending. The Android build pins the model archives, Sherpa AAR, LAME archive, Supertonic license, Pocket export and synthetic Alex input. The compliance artifact records the resolved Gradle graph, input and asset SHA-256 manifests, and the ARM64 libraries and their dynamic dependencies.

## Models and voices

| Component | Evidence and redistribution terms |
| --- | --- |
| Kokoro multilingual v1.0 (Dora, Alex and Santa) | hexgrad's Kokoro-82M is Apache-2.0. The Sherpa archive has an Apache-2.0 license and a README. Both are packaged with the model. Preserve license, notices and change attribution. The three exposed Spanish voice tensors match upstream byte for byte. Confirm the exact conversion of the weights and provenance of the legacy eSpeak data separately. [Upstream model and voices](https://huggingface.co/hexgrad/Kokoro-82M) |
| Piper DaveFX medium, es_ES | The original DaveFX distribution declares MIT at the matching historical revision. Its model card identifies the Nabu Casa dataset as CC0 and names the English Lessac base. The newer rdh-based model is a different revision. All 396 initializers in the optimized Sherpa graph match the historical distribution. Preserve attribution and check the base and conversion notices. The voice originates from Spanish as spoken in Spain and needs separate acceptance for the Latin American quality target. [Historical DaveFX card](https://huggingface.co/rhasspy/piper-voices/blob/2f8dbe0bb0dde986411632bf014a13cdbe6596e7/es/es_ES/davefx/medium/MODEL_CARD) · [Historical MIT declaration](https://huggingface.co/rhasspy/piper-voices/blob/2f8dbe0bb0dde986411632bf014a13cdbe6596e7/README.md) |
| PocketTTS Spanish and synthetic Alex | Kyutai and the Hushfox export declare CC BY 4.0 for the model and the conversion. The Alex collection declares CC BY 4.0. Preserve credits, links and modifications. The full export license is packaged. The original source and the creation path for the Alex sample require the remaining review recorded in [POCKET-NOTICE.md](POCKET-NOTICE.md). |
| Supertonic 3 INT8 and voice styles | © Supertone Inc., 2026. BigScience OpenRAIL-M, including paragraph 5 and Attachment A. Pass on the full terms and applicable use restrictions. The sample code's MIT license applies separately. All ten official voice styles reproduce the packaged `voice.bin` byte for byte. Verify the exact conversion lineage for the quantized ONNX graphs. [Model and license](https://huggingface.co/Supertone/supertonic-3/tree/3cadd1ee6394adea1bd021217a0e650ede09a323) |

## Code and native runtime

| Component | Evidence and redistribution terms |
| --- | --- |
| Sherpa-ONNX 1.13.8 | Upstream Apache-2.0. The ARM64 C and JNI libraries contain eSpeak-specific strings, and CMake includes the eSpeak NG and Piper phonemize forks. Treat the GPL dependency and its data as an open release blocker. [Source](https://github.com/k2-fsa/sherpa-onnx/tree/11afbd009a7f8c08f4bcf2fc1b265d0df4670fbf) |
| Sherpa-ONNX 2.0.1 | Experimental APK only. Upstream removed eSpeak and Piper phonemize in 2.x, and the inspected ARM64 libraries lack the eSpeak-specific strings present in 1.13.8. The UNAM Android experiment supplies Kotlin-generated phoneme code points to Kokoro and Piper and excludes both eSpeak data trees. It still requires device and listening validation before it can replace the baseline. [Source](https://github.com/k2-fsa/sherpa-onnx/tree/af2d8d81dbfa61c4cea4c568da78f3982edca005) · [Upstream removal](https://github.com/k2-fsa/sherpa-onnx/issues/3731) |
| eSpeak NG | GPL-3.0-or-later upstream. Sherpa 1.13.8 references the csukuangfj fork at `ed530aa113046142eb5115cf2fc9157854d0ffe1`, archive SHA-256 `e4e262cbe34f7fe21f91f1ba3397f2728e1f30eafbae7853f2b753a9ed13f0dd`. Match the packaged executable and language data to corresponding source, patches and build scripts, then determine the GPL obligations for the combined work before redistribution. [Source candidate](https://github.com/csukuangfj/espeak-ng/tree/ed530aa113046142eb5115cf2fc9157854d0ffe1) |
| Piper phonemize | MIT upstream. Sherpa 1.13.8 references the csukuangfj fork at `f3ff95afc03640bc1399e113e83361192a2fafb4`, archive SHA-256 `d9cca4e2bdc7d6dd8dffb96a4668283dbd3f77a9c194a3e530c1e8eba9406a5d`. Preserve copyright and license. Its eSpeak integration has separate obligations. [Source candidate](https://github.com/csukuangfj/piper-phonemize/tree/f3ff95afc03640bc1399e113e83361192a2fafb4) |
| ONNX Runtime 1.28.2 | MIT. Both ARM64 AARs contain `libonnxruntime.so` with version 1.28.2. Both versions of Sherpa pin the Android dependency archive to SHA-256 `01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d`. Preserve MIT and the relevant third-party notices. The ARM64 binary embeds build commit `33ca962`, which resolves in the upstream build fork. The APK includes the exact revision's MIT license and ThirdPartyNotices. Exact build flags and binary reproducibility remain under review. [Source revision](https://github.com/csukuangfj/onnxruntime/tree/33ca9628233dc8f002435e868d4c2e9f82766ca1) · [Android dependency pin](https://github.com/k2-fsa/sherpa-onnx/blob/v1.13.8/cmake/onnxruntime-android-aarch64.cmake) |
| LAME 3.100 | LGPL, per the upstream `COPYING` and source headers. The build statically links LAME into the JNI library. The compliance ZIP includes the source archive, license, JNI source, relinkable object, build script and relink instructions. An independent ARM64 relink with Android NDK r27c reproduced the CI library SHA-256 byte for byte. Share the materials with recipients under the applicable LGPL conditions. [Upstream](https://lame.sourceforge.io/) |
| PDFBox Android 2.0.27.0, Kotlin stdlib 2.0.21 and JetBrains annotations 13.0 | Maven metadata declares Apache-2.0. Preserve each applicable license, copyright and NOTICE. PDFBox's runtime adds Bouncy Castle. [PDFBox Android](https://github.com/TomRoush/PdfBox-Android) · [Kotlin](https://github.com/JetBrains/kotlin) · [Annotations](https://github.com/JetBrains/java-annotations) |
| Bouncy Castle `bcprov`, `bcpkix`, `bcutil` jdk15to18 1.72 | Transitive via PDFBox Android. Maven points to the Bouncy Castle license; retain the license and copyright notices. [License](https://www.bouncycastle.org/licence.html) |
| UNAM-G2P 0.1.0 | Apache-2.0 Python package with no declared runtime dependencies, used by the Linux experiment. SHA-256 of the source distribution is `0b7a1bb0e1b29bb20bdd889cfece3e439656f0afcae38f8eaa9d89a9fdc244ff`. The Kotlin port adapts IPA29, T29, TT, TT_INV and div_sil from © 2017 Carlos Daniel Hernandez Mena. Its license is bundled in the APK. A local adapter expands Spanish numbers locally and maps word stress and phones to each model vocabulary. [Source](https://github.com/CarlosDanielMena/UNAM-G2P) · [Distribution](https://pypi.org/project/unam-g2p/0.1.0/) |

The remaining binary audit must identify native dependencies folded into the AARs, map each to its precise source and build recipe, complete license texts and notices, and review the model rights listed above. License approval also requires evidence that a replacement phonemizer supports unrestricted text, punctuation, numbers and medical terminology in both target engines on Android. The Linux UNAM experiment generates a lexicon for its sample corpus for Kokoro and sends phoneme code points for Piper.

## Artifact evidence

- The matching ARM64 ONNX Runtime library in both AARs and the upstream build archive has SHA-256 `33847ad43bffe204699fd4a27f7f3603452a8cdaf2f9a44983a0bc31ffcf2da1`. The upstream declared Android build recipe patches library versioning and compiles against Microsoft ONNX Runtime. The ARM64 build string reads `git-branch=HEAD, git-commit-id=33ca962, fp8-kv-cache=1, build type=Release`. The resolved source revision reports 1.28.2. The bundled license SHA-256 is `2f07c72751aed99790b8a4869cf2311df85a860b22ded05fa22803587a48922c` and the bundled notices SHA-256 is `0e07b95f3a8d6230037707c5c4a2b554d12c4cb67369669ac255635528ffcee2`. [Source notices](https://github.com/csukuangfj/onnxruntime/blob/33ca9628233dc8f002435e868d4c2e9f82766ca1/ThirdPartyNotices.txt) [Build recipe](https://github.com/csukuangfj/onnxruntime-libs/blob/5cc3d2e84d9eade2562cf29a93fa3a520a75ca57/.github/workflows/android-shared.yaml)
- The Android build archives the verified Sherpa source snapshots and the pinned eSpeak and Piper phonemize forks in the legacy compliance ZIP. These sources are part of the evidence. Exact source-to-binary reproduction and the full set of corresponding materials remain open.
- Sherpa's source build also declares kaldi-native-fbank 1.22.3 (Apache-2.0), kaldi-decoder 0.3.0 (Apache-2.0), simple-sentencepiece 0.7, nlohmann/json 3.12.0 (MIT) and hclust-cpp 2026-02-25. Follow the CMake pins in the source archives and verify the exact configuration and notices for the shipped AAR, including utf8proc, Unicode data and any nested dependencies.
- The app packages the PDFBox Android license and NOTICE from `v2.0.27.0`, including glyph-list and Unicode credits, plus Bouncy Castle's 1.72 copyright and license text. The AndroidX and JUnit dependencies belong to the separate test APK or host tests. [PDFBox Android notices](https://github.com/TomRoush/PdfBox-Android/blob/v2.0.27.0/NOTICE.txt) · [Bouncy Castle 1.72 license source](https://github.com/bcgit/bc-java/blob/r1rv72/core/src/main/java/org/bouncycastle/LICENSE.java)

### Verified model provenance

| Asset | Verification |
| --- | --- |
| Kokoro voice table | `voices.bin` SHA-256 `1c5a5b983d3d50d8586d437a51f3faa2da7919ce76a013c081e65671a3447c29`. Tensor bytes at speaker IDs 28, 29 and 53 match upstream `ef_dora.pt`, `em_alex.pt` and `em_santa.pt` at revision `f3ff3571791e39611d31c381e3a41a3af07b4987`. [Voice metadata](https://huggingface.co/hexgrad/Kokoro-82M/blob/f3ff3571791e39611d31c381e3a41a3af07b4987/VOICES.md) |
| DaveFX ONNX | Source SHA-256 `6658b03b1a6c316ee4c265a9896abc1393353c2d9e1bca7d66c2c442e222a917`. Sherpa package SHA-256 `6826f9ac3fb4aac5c89c597f76ff32e84e7a0dea9469a6f18d1d387b696163eb`. All 396 shared named initializers match in shape, dtype and data. The optimized graph drops five initializers and fuses operators such as LayerNormalization and Gelu. [Source weights](https://huggingface.co/rhasspy/piper-voices/blob/2f8dbe0bb0dde986411632bf014a13cdbe6596e7/es/es_ES/davefx/medium/es_ES-davefx-medium.onnx) |
| Supertonic 3 styles | Sherpa's generator rebuilt the packaged binary from the ten official JSON styles. SHA-256 `67d5209b0ee8ce6c74105ffbe12fe6a7628aea3b4ba2fcb308a4a67938a93ce8`. [Styles](https://huggingface.co/Supertone/supertonic-3/tree/3cadd1ee6394adea1bd021217a0e650ede09a323/voice_styles) · [Generator](https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.1/scripts/supertonic/generate_voices_bin.py) |

### Android UI and playback dependencies

The redesigned Android UI uses AndroidX Core 1.15.0 for Android window insets and compatibility APIs. AndroidX Core is licensed under Apache-2.0. CI records the resolved runtime dependency tree. Retain the applicable AndroidX and transitive notices alongside the packaged Apache-2.0 text. Playback uses the Android platform MediaPlayer and MediaSession. [AndroidX source and license](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/LICENSE.txt) · [Core release](https://developer.android.com/jetpack/androidx/releases/core#1.15.0)


The redesign relink check rebuilt libmp3lame 3.100 from the CI source archive, linked it to the published `mp3.o` and reproduced SHA-256 `a3ed7f2e23a1f25eb47d0a29c5f39e059b50c0e203c6c380fb7077d0a4aa3ecc` for `libvoxmp3.so`. The format and historical baseline remain LGPL-2.0-or-later for the library. The combined-app distribution review remains open.

### Historical Beta 4 translation

The translation-specific llama.cpp library and optional Qwen model are retired in this build. Prior build attribution remains in the repository history at `d3298f6`. Legacy document links and the generated texts remain readable as library content.

### Editorial typography

Source Serif 4 and Manrope are bundled offline under SIL Open Font License 1.1. The unmodified font files and their upstream license notices come from Google Fonts revision `5026800714d07231937d92eb4cceabf06e05d74e`. The binaries are bundled with the original copyright notices. The application marks and vector artwork are original to VoxNatural AI.

| Font | SHA-256 of bundled font |
| --- | --- |
| Source Serif 4 | `97b2d4da6e3cb494b5a1e66ae176914d852ccabef49e0c02c0df25f3e39aca0b` |
| Manrope | `3ae11c49db0455a3cc33e37d380f20fdb8c7f8b41dc07625c177e3d87a9d6ae6` |

[Source Serif 4 license](https://github.com/google/fonts/blob/5026800714d07231937d92eb4cceabf06e05d74e/ofl/sourceserif4/OFL.txt) · [Manrope license](https://github.com/google/fonts/blob/5026800714d07231937d92eb4cceabf06e05d74e/ofl/manrope/OFL.txt)


## Integral experimental candidate

This variant removes the llama.cpp translation implementation and the model download interface. Previously imported documents and saved translations are retained. EPUB extraction uses Android XML and Java ZIP APIs, with no new external libraries. The conversion queue, dialog styling, storage inventory and pronunciation rules use existing platform APIs.

The candidate models in the [neural inventory](docs/INTEGRAL-MOTORES.md) are separate from the APK. The isolated KittenML Mini laboratory uses its published Apache-2.0 model and voice pack, ONNX Runtime and a host eSpeak NG phonemizer. Do not transplant that frontend or assume the voice model license covers the runtime's GPL obligations. The Android package's candidate release controls still depend on the existing model lineage, native-library notices, LGPL relinking materials and reference rights outlined above.

KittenTTS 2 Ternary is a separate laboratory model under the Stellon Labs Community license. Distribution of the model or an integrated product using it requires the full agreement, the specified Notice text and “Powered by KittenML”. Commercial use requires registration and is subject to financial thresholds. Output rights and use restrictions are defined separately in sections 4 and 5. The Resemble S3Gen MeanFlow codec is an independent input. [Stellon terms](https://huggingface.co/KittenML/kitten-tts-2/blob/c93cb7c271baa51d9ae8204d5277988906f235a2/LICENSE.md) · [Codec origin](https://huggingface.co/ResembleAI/chatterbox-turbo)

The isolated Android MOSS pilot consumes the upstream example and models from separate pinned distributions. Its tokenizer builds SentencePiece 0.2.1 at `31646a467d2051eb904e0b45de3a73e91fe1c1e3` (Apache-2.0). The example uses ONNX Runtime 1.20.0 (MIT). The provenance of the built-in Junhao prompt requires review separately from the model and code licenses. [Example](https://github.com/OpenMOSS/MOSS-TTS-Nano/tree/dc75ef90620157bc73cd2950614c79b4eba3ee01/examples/android_onnx_runtime) · [SentencePiece license](https://github.com/google/sentencepiece/blob/31646a467d2051eb904e0b45de3a73e91fe1c1e3/LICENSE)
