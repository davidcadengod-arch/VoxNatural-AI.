#!/usr/bin/env python3
"""Run one isolated CPU configuration on the same local Spanish corpus."""
import argparse
import hashlib
import importlib.metadata
import json
import os
import platform
import re
import resource
import time
import wave
from pathlib import Path

import numpy as np


def prepare_pocket(directory, threads):
    import sherpa_onnx as sherpa

    files = {
        "lm_flow": "lm_flow.int8.onnx", "lm_main": "lm_main.int8.onnx",
        "encoder": "encoder.onnx", "decoder": "decoder.int8.onnx",
        "text_conditioner": "text_conditioner.onnx", "vocab_json": "vocab.json",
        "token_scores_json": "token_scores.json",
    }
    config = sherpa.OfflineTtsPocketModelConfig(
        **{key: str(directory / name) for key, name in files.items()}
    )
    model = sherpa.OfflineTtsModelConfig(pocket=config, num_threads=threads, provider="cpu")
    tts = sherpa.OfflineTts(sherpa.OfflineTtsConfig(model=model, max_num_sentences=1))
    params = sherpa.GenerationConfig()
    with wave.open(str(directory / "reference.wav")) as reference:
        params.reference_sample_rate = reference.getframerate()
        params.reference_audio = (
            np.frombuffer(reference.readframes(reference.getnframes()), "<i2").astype(np.float32) / 32768
        ).tolist()
    params.num_steps = 10
    params.speed = 0.97
    params.extra = {"seed": "724"}

    def generate(segment):
        result = tts.generate(segment, params)
        return np.asarray(result.samples, dtype=np.float32), result.sample_rate

    return generate, importlib.metadata.version("sherpa-onnx")


def prepare_kitten(directory, threads, precision, voice):
    from kittenml import KittenTTS2Tiny

    tts = KittenTTS2Tiny(str(directory), device="cpu", threads=threads)
    entry = tts.config["languages"]["es"]
    if precision == "int4":
        entry["model_file"] = "kitten_tts_2_mini_int4.onnx"
    tts.phonemize("Preparación.", "es")
    tts._session("es")
    language, key = tts.resolve_voice(voice, "es")
    tts._pack(language, key)

    def generate(segment):
        return tts.generate(segment, voice=voice, language=language, speed=0.97), tts.sample_rate

    return generate, importlib.metadata.version("onnxruntime")


def segments(text):
    for paragraph in text.split("\n\n"):
        pending = ""
        for sentence in re.split(r"(?<=[.!?])\s+", paragraph.strip()):
            if len(pending) + len(sentence) > 260 and pending:
                yield pending
                pending = ""
            pending = (pending + " " + sentence).strip()
        if pending:
            yield pending


def signal_checks(samples, rate):
    windows = samples[:len(samples) // (rate // 100) * (rate // 100)].reshape(-1, rate // 100)
    silent = np.max(np.abs(windows), axis=1) < 0.00316
    transitions = np.flatnonzero(np.diff(np.r_[False, silent, False]))
    runs = np.diff(transitions)[::2]
    return {
        "peak": float(np.max(np.abs(samples))),
        "rms": float(np.sqrt(np.mean(samples * samples))),
        "samples_at_full_scale": int(np.count_nonzero(np.abs(samples) >= 0.999)),
        "longest_quiet_run_seconds": float(runs.max(initial=0) / 100),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("engine", choices=("pocket", "kitten"))
    parser.add_argument("directory", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("code")
    parser.add_argument("--threads", type=int, default=1)
    parser.add_argument("--precision", choices=("int8", "int4"), default="int8")
    parser.add_argument("--voice", default="Lucia")
    parser.add_argument("--limit", type=int)
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Z0-9]{3,12}", args.code):
        parser.error("sample code must use 3–12 ASCII uppercase letters or digits")
    os.environ["HF_HUB_OFFLINE"] = "1"
    corpus = (Path(__file__).parent / "fixtures/narracion-es.txt").read_bytes()
    excerpts = list(segments(corpus.decode()))[:args.limit]
    args.output.mkdir(parents=True, exist_ok=True)
    start = time.perf_counter()
    if args.engine == "pocket":
        generate, version = prepare_pocket(args.directory, args.threads)
    else:
        generate, version = prepare_kitten(args.directory, args.threads, args.precision, args.voice)
    init_seconds = time.perf_counter() - start
    measurements = []
    audio_parts = []
    for segment in excerpts:
        before = time.perf_counter()
        pcm, rate = generate(segment)
        elapsed = time.perf_counter() - before
        assert len(pcm) >= rate and np.isfinite(pcm).all() and np.max(np.abs(pcm)) > 0.003
        measurement = signal_checks(pcm, rate)
        measurement.update(seconds=elapsed, audio_seconds=len(pcm) / rate)
        measurements.append(measurement)
        audio_parts.append(pcm)
    joined = []
    for i, part in enumerate(audio_parts):
        if i:
            joined.append(np.zeros(round(rate * 0.18), dtype=np.float32))
        joined.append(part)
    samples = np.concatenate(joined)
    data = np.round(np.clip(samples, -1, 1) * 32767).astype("<i2").tobytes()
    output = args.output / (args.code + ".wav")
    with wave.open(str(output), "wb") as target:
        target.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        target.writeframes(data)
    synthesis = sum(segment["seconds"] for segment in measurements)
    duration = sum(segment["audio_seconds"] for segment in measurements)
    print(json.dumps({
        "code": args.code, "engine": args.engine, "precision": args.precision,
        "host": platform.machine(), "runtime": version, "threads": args.threads,
        "corpus_sha256": hashlib.sha256(corpus).hexdigest(), "fragments": len(excerpts),
        "init_seconds": init_seconds, "first_audio_seconds": init_seconds + measurements[0]["seconds"],
        "synthesis_seconds": synthesis, "total_seconds": time.perf_counter() - start,
        "audio_seconds": len(samples) / rate, "rtf": synthesis / duration,
        "max_rss_mib": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024,
        "wav_sha256": hashlib.sha256(output.read_bytes()).hexdigest(),
        "signal": signal_checks(samples, rate), "segments": measurements
    }, ensure_ascii=False))


if __name__ == "__main__":
    main()
