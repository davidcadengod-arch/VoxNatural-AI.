"""Check the offline assets and native ABI in a VoxNatural APK."""

import argparse
from pathlib import Path
from zipfile import ZipFile


MODELS = {
    "kokoro": ("model.onnx", "voices.bin", "tokens.txt", "LICENSE"),
    "piper": ("model.onnx", "tokens.txt", "MODEL_CARD"),
    "pocket": (
        "lm_flow.int8.onnx",
        "lm_main.int8.onnx",
        "encoder.onnx",
        "decoder.int8.onnx",
        "text_conditioner.onnx",
        "vocab.json",
        "token_scores.json",
        "reference.wav",
        "reference.sha256",
        "VOICE-NOTICE.txt",
        "LICENSE",
    ),
    "supertonic": (
        "duration_predictor.int8.onnx",
        "text_encoder.int8.onnx",
        "vector_estimator.int8.onnx",
        "vocoder.int8.onnx",
        "tts.json",
        "unicode_indexer.bin",
        "voice.bin",
        "LICENSE",
    ),
}


def verify(path: Path, phonemizer: str) -> None:
    required = {
        f"assets/{engine}/{filename}"
        for engine, filenames in MODELS.items()
        for filename in filenames
    }
    required.update(
        (
            "lib/arm64-v8a/libvoxmp3.so",
            "assets/fonts/SourceSerif4.ttf",
            "assets/fonts/Manrope.ttf",
            "assets/licenses/SourceSerif4-OFL.txt",
            "assets/licenses/Manrope-OFL.txt",
            "lib/arm64-v8a/libsherpa-onnx-jni.so",
            "assets/licenses/THIRD_PARTY_NOTICES.md",
            "assets/licenses/LAME-LGPL.txt",
            "assets/licenses/PDFBox-Android-LICENSE.txt",
            "assets/licenses/PDFBox-Android-NOTICE.txt",
            "assets/licenses/Bouncy-Castle-1.72.txt",
            "assets/licenses/Apache-2.0.txt",
            "assets/licenses/UNAM-G2P-APACHE-2.0.txt",
            "assets/licenses/ONNX-Runtime-1.28.2-LICENSE.txt",
            "assets/licenses/ONNX-Runtime-1.28.2-ThirdPartyNotices.txt",
        )
    )
    apk_bytes = path.stat().st_size
    with ZipFile(path) as apk:
        entries = {entry.filename: entry.file_size for entry in apk.infolist()}
        if any("voxtranslate" in entry or "llama.cpp" in entry for entry in entries):
            raise ValueError("Unexpected retired translation assets")
        missing = sorted(name for name in required if not entries.get(name))
        if missing:
            raise ValueError("Missing or empty APK entries: " + ", ".join(missing))
        abis = {
            name.split("/")[1]
            for name in entries
            if name.startswith("lib/") and name.endswith(".so")
        }
        if abis != {"arm64-v8a"}:
            raise ValueError(f"Unexpected native ABIs: {sorted(abis)}")
        if phonemizer == "unam":
            if not entries.get("assets/licenses/Sherpa-2.0.1-NATIVE-NOTICES.txt"):
                raise ValueError("Missing Sherpa-ONNX 2.0.1 native license notices")
            if any("/espeak-ng-data/" in name for name in entries):
                raise ValueError("The UNAM APK must exclude eSpeak data")
        else:
            for license_name in ("Piper-phonemize-MIT.txt", "eSpeak-NG-GPL-3.0.txt"):
                if not entries.get(f"assets/licenses/{license_name}"):
                    raise ValueError(f"Missing legacy license: {license_name}")
            for engine in ("kokoro", "piper"):
                data = f"assets/{engine}/espeak-ng-data/"
                if not any(name.startswith(data) and size for name, size in entries.items()):
                    raise ValueError(f"Missing phonemizer data for {engine}")
        model_copies = sum(size for name, size in entries.items()
                           if name.startswith(tuple(f"assets/{engine}/" for engine in MODELS)))
        native_copies = sum(size for name, size in entries.items() if name.startswith("lib/"))
        projected = apk_bytes + model_copies + native_copies
        if projected > 4_500_000_000:
            raise ValueError(f"APK and required model/native copies exceed 4.5 GB: {projected}")
        corrupt = apk.testzip()
        if corrupt:
            raise ValueError(f"Corrupt APK entry: {corrupt}")
    print(f"{path}: integrity, ARM64, and all four offline model bundles verified")
    print(f"apk_file_bytes={apk_bytes}; apk_and_required_copies_projection_bytes={projected}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--phonemizer", choices=("legacy", "unam"), default="legacy")
    args = parser.parse_args()
    verify(args.apk, args.phonemizer)
