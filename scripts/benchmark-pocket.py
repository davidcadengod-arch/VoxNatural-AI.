#!/usr/bin/env python3
"""Measure PocketTTS on a fixed corpus. Run with sherpa-onnx==2.0.1 and numpy."""
import argparse
import hashlib
import importlib.metadata
import json
import platform
import resource
import statistics
import time
import wave
from pathlib import Path

import numpy as np
import sherpa_onnx as sherpa


CORPUS = (
    "La mañana llegó lentamente. —¿Qué encontraremos al otro lado? —preguntó Ana. "
    "Nadie contestó. Ella abrió la puerta y sostuvo el farol hasta que volvió a oír los pasos.",
    "El informe describe una dosis de dos coma cinco miligramos. La anestesiología atiende "
    "a pacientes con hipertensión y diabetes. ¿Cuándo será la próxima consulta?",
)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("--threads", type=int, default=4)
    parser.add_argument("--steps", type=int, default=10)
    parser.add_argument("--cache", type=int, default=50)
    parser.add_argument("--repeat", type=int, default=2)
    args = parser.parse_args()
    files = {"lm_flow": "lm_flow.int8.onnx", "lm_main": "lm_main.int8.onnx",
             "encoder": "encoder.onnx", "decoder": "decoder.int8.onnx",
             "text_conditioner": "text_conditioner.onnx", "vocab_json": "vocab.json",
             "token_scores_json": "token_scores.json"}
    config = sherpa.OfflineTtsPocketModelConfig(**{k: str(args.model / v) for k, v in files.items()},
                                                voice_embedding_cache_capacity=args.cache)
    start = time.perf_counter()
    tts = sherpa.OfflineTts(sherpa.OfflineTtsConfig(
        model=sherpa.OfflineTtsModelConfig(pocket=config, num_threads=args.threads, provider="cpu"),
        max_num_sentences=1))
    init = time.perf_counter() - start
    with wave.open(str(args.model / "reference.wav")) as wav:
        reference = np.frombuffer(wav.readframes(wav.getnframes()), "<i2").astype(np.float32) / 32768
        rate = wav.getframerate()
    gen = sherpa.GenerationConfig()
    gen.reference_audio = reference.tolist()
    gen.reference_sample_rate = rate
    gen.num_steps = args.steps
    gen.speed = .97
    gen.extra = {"seed": "724"}
    measurements = []
    for _ in range(args.repeat):
        for sentence in CORPUS:
            start = time.perf_counter()
            audio = tts.generate(sentence, gen)
            elapsed = time.perf_counter() - start
            samples = np.asarray(audio.samples)
            assert len(samples) > audio.sample_rate and np.isfinite(samples).all()
            assert np.max(np.abs(samples)) > .001
            duration = len(samples) / audio.sample_rate
            pcm = np.round(np.clip(samples, -1, 1) * 32767).astype("<i2")
            measurements.append({"seconds": elapsed, "audio_seconds": duration, "rtf": elapsed / duration,
                                 "pcm16_sha256": hashlib.sha256(pcm.tobytes()).hexdigest()})
    results = dict(host=platform.machine(), runtime=importlib.metadata.version("sherpa-onnx"),
                   threads=args.threads, steps=args.steps, cache=args.cache, init_seconds=init,
                   max_rss_mib=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024,
                   median_rtf=statistics.median(x["rtf"] for x in measurements), samples=measurements)
    print(json.dumps(results))


if __name__ == "__main__":
    main()
