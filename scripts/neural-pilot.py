#!/usr/bin/env python3
"""Evaluate one pinned set of public model weights on host CPU."""
import argparse
import hashlib
import importlib.util
import json
import os
import platform
import random
import resource
import shutil
import subprocess
import sys
import time
import urllib.request
import wave
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
SPEC = importlib.util.spec_from_file_location("comparison", ROOT / "scripts/compare-neural-voices.py")
COMMON = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(COMMON)
REPOS = {m["repository"]: m for m in json.loads((ROOT / "docs/neural-inventory-2026-11.json").read_text())["models"]}
QWEN = {"qwen06": "Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice", "qwen17": "Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice"}
CODES = {"qwen06": "A7F", "qwen17": "C6T", "moss": "N5J", "chatterbox": "V3B", "voxcpm": "R7Q",
         "chatterbox-latam": "E2S", "kitten-packed": "H8L", "kitten-full": "M2N", "zonos-keep2": "S9K",
         "zonos-full": "D4G", "zonos-joy": "U5L", "zonos-grief": "L9E"}
ZONOS_CONTROLS = {"zonos-joy": "emotions.happy=2", "zonos-grief": "emotions.sad=2"}


def download(repo, entry, target):
    model = REPOS[repo]
    revision, name = model["revision"], entry["path"]
    url = f"https://huggingface.co/{repo}/resolve/{revision}/{name}"
    target.parent.mkdir(parents=True, exist_ok=True)
    temporary = target.with_suffix(target.suffix + ".part")
    try:
        with urllib.request.urlopen(url, timeout=120) as response, temporary.open("wb") as local:
            shutil.copyfileobj(response, local, length=1024 * 1024)
        with temporary.open("rb") as local:
            digest = hashlib.file_digest(local, "sha256").hexdigest()
        assert temporary.stat().st_size == entry["bytes"], name
        if "hub_sha256" in entry:
            assert digest == entry["hub_sha256"], name
        elif entry.get("git_blob_id"):
            header = f"blob {temporary.stat().st_size}\0".encode()
            assert hashlib.sha1(header + temporary.read_bytes()).hexdigest() == entry["git_blob_id"], name
        temporary.replace(target)
    finally:
        temporary.unlink(missing_ok=True)
    print(f"verified {repo}/{name}", file=sys.stderr, flush=True)
    return dict(repository=repo, revision=revision, name=name, bytes=entry["bytes"], sha256=digest)


def fetch(case, models):
    records = []

    def add(repo, prefix=Path(), choose=lambda name: not name.startswith("."), remap=None):
        for entry in REPOS[repo]["files"]:
            name = entry["path"]
            if choose(name):
                records.append(download(repo, entry, models / prefix / (remap or {}).get(name, name)))

    if case in QWEN:
        add(QWEN[case])
    elif case == "moss":
        for suffix in ("MOSS-TTS-Nano-100M-ONNX", "MOSS-Audio-Tokenizer-Nano-ONNX"):
            add("OpenMOSS-Team/" + suffix, Path(suffix))
    elif case == "voxcpm":
        add("openbmb/VoxCPM2")
    elif case.startswith("chatterbox"):
        shared = {"ve.pt", "conds.pt", "Cangjie5_TC.json"}
        general = {"t3_mtl23ls_v2.safetensors", "s3gen.pt", "grapheme_mtl_merged_expanded_v1.json"}
        add("ResembleAI/chatterbox", choose=lambda n: n in (shared | general if case=="chatterbox" else shared))
        if case=="chatterbox-latam":
            regional = {"t3_es_mx_latam.safetensors", "s3gen_v3.pt", "grapheme_mtl_merged_expanded_v1.json"}
            add("ResembleAI/Chatterbox-Multilingual-es-mx-latam", choose=lambda n: n in regional,
                remap={"s3gen_v3.pt": "s3gen.pt"})
    elif case.startswith("kitten-"):
        from huggingface_hub import HfApi

        repo = "KittenML/kitten-tts-2"
        weights = "lm/model-ternary.safetensors" if case.endswith("-packed") else "lm/model.safetensors"
        add(repo, choose=lambda n: n in {"config.json", "LICENSE.md", weights, "speaker/model.safetensors"}
            or (n.startswith("lm/") and n.endswith((".json", ".txt"))))
        hub = HfApi().model_info(repo, revision=REPOS[repo]["revision"], files_metadata=True)
        voices = {"voices/voices.json", "voices/157_abuela_es.npz", "voices/157_abuela_es.wav"}
        found = set()
        for entry in hub.siblings:
            if entry.rfilename in voices:
                found.add(entry.rfilename)
                item = {"path": entry.rfilename, "bytes": entry.size, "git_blob_id": entry.blob_id}
                if entry.lfs:
                    item["hub_sha256"] = entry.lfs.sha256
                REPOS[repo]["files"].append(item)
        assert found == voices, voices - found
        add(repo, choose=lambda n: n in voices)
        codec = "ResembleAI/chatterbox-turbo"
        repository_cache = models / "hub" / ("models--" + codec.replace("/", "--"))
        revision = REPOS[codec]["revision"]
        add(codec, repository_cache / "snapshots" / revision,
            choose=lambda n: n == "s3gen_meanflow.safetensors")
        refs = repository_cache / "refs"
        refs.mkdir(parents=True, exist_ok=True)
        (refs / "main").write_text(revision)
    elif case.startswith("zonos-"):
        codec = "gguf/zac.gguf" if case == "zonos-full" else "gguf/zac-keep2.gguf"
        files = {"gguf/backbone-ptq.gguf", codec}
        if case in ZONOS_CONTROLS:
            files.add("gguf/steer.gguf")
        add("Zyphra/ZONOS3-Mini", choose=files.__contains__,
            remap={codec: "gguf/zac-keep2.gguf"})
    return records


def setup(case, models, source, threads):
    if case == "moss":
        sys.path.insert(0, str(source))
        from onnx_tts_runtime import OnnxTtsRuntime

        runtime = OnnxTtsRuntime(model_dir=models, thread_count=threads, output_dir=models / "scratch")

        def synthesize(text):
            result = runtime.synthesize(text=text, voice="Junhao", enable_wetext=False,
                                        enable_normalize_tts_text=False, seed=724)
            audio = np.asarray(result["waveform"])
            return audio.mean(axis=1) if audio.ndim == 2 else audio, result["sample_rate"]

        return synthesize
    if case.startswith("zonos-"):
        from soundfile import read

        def synthesize(text):
            target = models / "sample.wav"
            control = ["--control", ZONOS_CONTROLS[case]] if case in ZONOS_CONTROLS else []
            target.unlink(missing_ok=True)
            subprocess.run([str(source / "servers/ggml/build/zonos3-cli"),
                            str(models / "gguf/backbone-ptq.gguf"), "--tts", text,
                            str(target), "--seed", "724", *control], check=True)
            return read(target, dtype="float32")

        return synthesize

    import torch

    torch.set_num_threads(threads)
    torch.set_num_interop_threads(1)
    torch.manual_seed(724)
    random.seed(724)
    if case in QWEN:
        from qwen_tts import Qwen3TTSModel

        runtime = Qwen3TTSModel.from_pretrained(str(models), device_map="cpu", dtype=torch.bfloat16,
                                               attn_implementation="sdpa", local_files_only=True)

        def synthesize(text):
            chunks, rate = runtime.generate_custom_voice(text=text, language="Spanish", speaker="Ryan")
            return chunks[0], rate

        return synthesize
    if case.startswith("chatterbox"):
        import chatterbox.mtl_tts as chatterbox

        checkpoint = "v2"
        if case == "chatterbox-latam":
            checkpoint = "t3_es_mx_latam.safetensors"
            original_class = chatterbox.S3Gen

            class V3Codec(original_class):
                def load_state_dict(self, state_dict, *args, **kwargs):
                    # V3 serializes the trained tensors without the deterministic
                    # log-mel frontend buffers. Keep strict checking for all model weights.
                    buffers = {"tokenizer._mel_filters", "tokenizer.window"}
                    current = self.state_dict()
                    populated = dict(state_dict)
                    for key in buffers - state_dict.keys():
                        populated[key] = current[key]
                    return super().load_state_dict(populated, *args, **kwargs)

            chatterbox.S3Gen = V3Codec
        try:
            runtime = chatterbox.ChatterboxMultilingualTTS.from_local(models, "cpu", t3_model=checkpoint)
        finally:
            if case == "chatterbox-latam":
                chatterbox.S3Gen = original_class
        return lambda text: (runtime.generate(text, language_id="es").squeeze().cpu().numpy(), runtime.sr)
    if case == "voxcpm":
        from voxcpm import VoxCPM

        runtime = VoxCPM(str(models), enable_denoiser=False, optimize=False, device="cpu")
        return lambda text: (runtime.generate(text=text, cfg_value=2.0, inference_timesteps=10),
                             runtime.tts_model.sample_rate)
    if case.startswith("kitten-"):
        from kittenml import KittenTTS

        runtime = KittenTTS(str(models), device="cpu", cache_dir=str(models / "hub"), weights=case.removeprefix("kitten-"))

        def synthesize(text):
            # Record the raw decoder chunks before the official postprocessing so
            # we can distinguish decoder failures from early stop and trim issues.
            chunks = []
            for chunk in runtime.generate_stream(text, voice="SpanishAbuela", normalize=False, advanced={"seed": 724}):
                samples = np.asarray(chunk)
                print(json.dumps(dict(decoder_shape=list(samples.shape), decoder_samples=samples.size,
                                      nonfinite=int(np.count_nonzero(~np.isfinite(samples))))), file=sys.stderr, flush=True)
                chunks.append(chunk)
            from kittenml.kittentts2.text import join_chunks
            joined = join_chunks(chunks, runtime.sample_rate)
            if joined is None:
                raise ValueError("Kitten emitted no audio tokens")
            return joined, runtime.sample_rate

        return synthesize
    raise ValueError(case)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("case", choices=tuple(CODES))
    parser.add_argument("assets", type=Path)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=Path("qa-lab"))
    parser.add_argument("--fetch", action="store_true")
    parser.add_argument("--threads", type=int, default=4)
    parser.add_argument("--limit", type=int, default=4)
    args = parser.parse_args()
    args.assets = args.assets.resolve()
    args.assets.mkdir(parents=True, exist_ok=True)
    args.output.mkdir(parents=True, exist_ok=True)
    if args.fetch:
        records = fetch(args.case, args.assets)
        (args.output / "inputs.json").write_text(json.dumps(records, indent=2) + "\n")
        return
    assert (args.output / "inputs.json").is_file()
    os.environ.update({"HF_HUB_OFFLINE": "1", "TRANSFORMERS_OFFLINE": "1",
                       "OMP_NUM_THREADS": str(args.threads), "MKL_NUM_THREADS": str(args.threads)})
    corpus = (ROOT / "scripts/fixtures/narracion-es.txt").read_bytes()
    start = time.perf_counter()
    generate = setup(args.case, args.assets, args.source.resolve(), args.threads)
    initialization = time.perf_counter() - start
    measures, segments = [], []
    rate = None
    for index, excerpt in enumerate(list(COMMON.segments(corpus.decode()))[:args.limit], 1):
        before = time.perf_counter()
        audio, sample_rate = generate(excerpt)
        duration = time.perf_counter() - before
        values = np.asarray(audio, dtype=np.float32).squeeze()
        nonfinite = int(np.count_nonzero(~np.isfinite(values)))
        if values.ndim != 1 or values.size <= sample_rate or nonfinite:
            raise ValueError(f"{args.case}, segment {index}: {values.shape=} {sample_rate=} {nonfinite=}")
        assert float(np.max(np.abs(values))) > 0.003
        assert rate is None or rate == sample_rate
        rate = sample_rate
        measures.append(dict(seconds=duration, audio_seconds=len(values) / rate, signal=COMMON.signal_checks(values, rate)))
        if segments:
            segments.append(np.zeros(round(rate * 0.18), dtype=np.float32))
        segments.append(values)
        print(json.dumps(measures[-1]), file=sys.stderr, flush=True)

    data = np.round(np.clip(np.concatenate(segments), -1, 1) * 32767).astype("<i2")
    sample = args.output / "blind" / f"{CODES[args.case]}.wav"
    sample.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(sample), "wb") as file:
        file.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        file.writeframes(data.tobytes())
    report = dict(case=args.case, code=CODES[args.case], cpu=platform.machine(), threads=args.threads,
                  corpus_sha256=hashlib.sha256(corpus).hexdigest(), initialization=initialization,
                  elapsed=time.perf_counter()-start, segments=measures,
                  rtf=sum(m["seconds"] for m in measures)/sum(m["audio_seconds"] for m in measures),
                  maximum_rss_mib=max(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
                                      resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss)/1024,
                  wav_sha256=hashlib.sha256(sample.read_bytes()).hexdigest())
    (args.output / "measurement.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
