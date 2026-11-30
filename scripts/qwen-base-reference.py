#!/usr/bin/env python3
"""Run the upstream Qwen Base checkpoint against the Arm deployment's prompt and voice."""
import argparse
import hashlib
import json
import os
import resource
import time
from pathlib import Path

from importlib import import_module

pilot = import_module("neural-pilot")
MODEL = "Qwen/Qwen3-TTS-12Hz-0.6B-Base"


def synthesize(weights, destination):
    import numpy as np
    import soundfile as sf
    import torch
    from qwen_tts import Qwen3TTSModel

    model_assets = Path(os.environ["QWEN_MODEL_PATH"]) / "assets"
    waveform = model_assets / "fast_speaker.wav"
    transcript = model_assets / "fast_speaker.txt"
    text = os.environ["QWEN_PROMPT"]
    torch.set_num_threads(2)
    torch.set_num_interop_threads(1)
    torch.manual_seed(12345)

    start = time.monotonic()
    voice = Qwen3TTSModel.from_pretrained(str(weights), device_map="cpu", dtype=torch.bfloat16,
                                          attn_implementation="sdpa", local_files_only=True)
    loaded = time.monotonic()
    reference = voice.create_voice_clone_prompt(ref_audio=str(waveform), ref_text=transcript.read_text().strip())
    conditioned = time.monotonic()
    chunks, rate = voice.generate_voice_clone(text=text, language="Spanish", voice_clone_prompt=reference)
    finished = time.monotonic()
    samples = np.asarray(chunks[0], dtype=np.float32)
    if rate <= 0 or samples.size <= rate or not np.isfinite(samples).all() or float(samples.std()) <= 0.003:
        raise ValueError("The upstream model did not produce a valid waveform")

    audio = destination / "B6V.wav"
    sf.write(audio, samples, rate, subtype="FLOAT")
    audio_seconds = samples.size / rate
    measurement = {
        "repository": MODEL,
        "revision": pilot.REPOS[MODEL]["revision"],
        "audio_seconds": audio_seconds,
        "load_seconds": loaded - start,
        "reference_seconds": conditioned - loaded,
        "synthesis_seconds": finished - conditioned,
        "rtf": (finished - conditioned) / audio_seconds,
        "rss_kib": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
        "prompt_sha256": hashlib.sha256(text.encode()).hexdigest(),
        "reference_sha256": hashlib.sha256(waveform.read_bytes()).hexdigest(),
        "transcript_sha256": hashlib.sha256(transcript.read_bytes()).hexdigest(),
        "wav_sha256": hashlib.sha256(audio.read_bytes()).hexdigest(),
    }
    (destination / "upstream-measurement.json").write_text(json.dumps(measurement, indent=2) + "\n")
    print(json.dumps(measurement, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("weights", type=Path)
    parser.add_argument("--fetch", action="store_true")
    arguments = parser.parse_args()
    if arguments.fetch:
        files = (file for file in pilot.REPOS[MODEL]["files"] if not file["path"].startswith("."))
        print(json.dumps([pilot.download(MODEL, file, arguments.weights / file["path"]) for file in files], indent=2))
    else:
        synthesize(arguments.weights, Path("qa-qwen"))
