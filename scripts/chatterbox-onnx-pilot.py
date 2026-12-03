#!/usr/bin/env python3
"""Compare the multilingual Chatterbox ONNX variants with a shared voice and codec."""
import argparse
import hashlib
import json
from pathlib import Path
import resource
import time

import numpy as np


REPO = 'onnx-community/chatterbox-multilingual-ONNX'
REVISION = '452d3f434aa592098f1eedac9099f33642ab2da5'
LANGUAGE_GRAPHS = {'fp32': 'language_model', 'fp16': 'language_model_fp16', 'q4': 'language_model_q4'}
TEXT = 'El tren se detuvo antes de llegar al pueblo.'
START, STOP, RATE = 6561, 6562, 24000


def sha256(path):
    with path.open('rb') as data:
        return hashlib.file_digest(data, 'sha256').hexdigest()


def provision(directory):
    from huggingface_hub import HfApi, hf_hub_download

    model = HfApi().model_info(REPO, revision=REVISION, files_metadata=True)
    assert model.sha == REVISION
    graphs = {'speech_encoder', 'embed_tokens', 'conditional_decoder', *LANGUAGE_GRAPHS.values()}
    paths = {f'onnx/{graph}{suffix}' for graph in graphs for suffix in ('.onnx', '.onnx_data')}
    paths.update(('tokenizer.json', 'tokenizer_config.json', 'default_voice.wav'))
    manifest = []
    for entry in model.siblings:
        if entry.rfilename not in paths:
            continue
        path = Path(hf_hub_download(REPO, entry.rfilename, revision=REVISION, local_dir=directory))
        assert path.stat().st_size == entry.size
        checksum = sha256(path)
        if entry.lfs:
            assert checksum == entry.lfs.sha256
        else:
            header = f'blob {entry.size}\0'.encode()
            assert hashlib.sha1(header + path.read_bytes()).hexdigest() == entry.blob_id
        manifest.append({'name': entry.rfilename, 'bytes': entry.size, 'sha256': checksum})
    assert {entry['name'] for entry in manifest} == paths
    return {'repository': REPO, 'revision': REVISION, 'inputs': manifest}


def synthesize(directory, precision, output, seed):
    # Based on the pinned MIT-licensed inference example by Vladislav Bronzov,
    # Xenova and Resemble AI. The pilot keeps the supplied voice and watermark.
    import librosa
    import onnxruntime as ort
    import perth
    import soundfile as sf
    from transformers import AutoTokenizer

    options = ort.SessionOptions()
    options.intra_op_num_threads = 4
    options.inter_op_num_threads = 1

    def session(name):
        return ort.InferenceSession(directory / 'onnx' / (name + '.onnx'), options,
                                    providers=['CPUExecutionProvider'])

    start = time.monotonic()
    encoder = session('speech_encoder')
    embeddings = session('embed_tokens')
    language = session(LANGUAGE_GRAPHS[precision])
    decoder = session('conditional_decoder')
    tokenizer = AutoTokenizer.from_pretrained(directory, local_files_only=True)
    loaded = time.monotonic()

    reference = directory / 'default_voice.wav'
    audio, _ = librosa.load(reference, sr=RATE)
    condition, prompt, speaker, features = encoder.run(None, {'audio_values': audio[None, :].astype(np.float32)})
    ids = tokenizer('[es]' + TEXT, return_tensors='np')['input_ids'].astype(np.int64)
    positions = np.where(ids >= START, 0, np.arange(ids.shape[1])[None, :] - 1)
    exaggeration = np.asarray([0.5], dtype=np.float32)

    def embed(tokens, position):
        return embeddings.run(None, {'input_ids': tokens, 'position_ids': position, 'exaggeration': exaggeration})[0]

    hidden = np.concatenate((condition, embed(ids, positions)), axis=1)
    mask = np.ones(hidden.shape[:2], dtype=np.int64)
    input_types = {value.name: value.type for value in language.get_inputs()}
    def dtype(name):
        return np.float16 if input_types[name] == 'tensor(float16)' else np.float32

    keys = [f'past_key_values.{layer}.{what}' for layer in range(30) for what in ('key', 'value')]
    past = {key: np.zeros((1, 16, 0, 64), dtype=dtype(key)) for key in keys}
    tokens = [START]
    first_token = None
    random = np.random.default_rng(seed) if seed is not None else None
    for index in range(224):
        logits, *cached = language.run(None, {'inputs_embeds': hidden.astype(dtype('inputs_embeds'), copy=False),
                                             'attention_mask': mask, **past})
        scores = logits[0, -1].copy()
        penalized = scores[tokens]
        scores[tokens] = np.where(penalized < 0, penalized * 1.2, penalized / 1.2)
        if random is None:
            next_token = int(scores.argmax())
        else:
            top = np.argpartition(scores, -40)[-40:]
            logits = scores[top].astype(np.float64) / 0.85
            probabilities = np.exp(logits - logits.max())
            next_token = int(random.choice(top, p=probabilities / probabilities.sum()))
        if first_token is None:
            first_token = time.monotonic()
        if next_token == STOP:
            break
        tokens.append(next_token)
        hidden = embed(np.array([[next_token]], dtype=np.int64), np.array([[index + 1]], dtype=np.int64))
        mask = np.concatenate((mask, np.ones((1, 1), dtype=np.int64)), axis=1)
        past = dict(zip(keys, cached, strict=True))
    else:
        raise ValueError(f'The model did not reach end-of-speech in 224 steps ({len(set(tokens))} distinct codes)')
    generated = time.monotonic()
    words = np.concatenate((prompt, np.asarray([tokens[1:]], dtype=np.int64)), axis=1)
    wav = decoder.run(None, {'speech_tokens': words, 'speaker_embeddings': speaker, 'speaker_features': features})[0].squeeze()
    decoded = time.monotonic()
    wav = np.asarray(perth.PerthImplicitWatermarker().apply_watermark(wav, sample_rate=RATE))
    if wav.ndim != 1 or wav.size <= RATE or not np.isfinite(wav).all() or float(wav.std()) <= 0.003:
        raise ValueError('The model did not produce a valid waveform')
    sf.write(output, wav, RATE, subtype='PCM_16')
    return {'precision': precision, 'seed': seed, 'load_seconds': loaded-start, 'first_speech_token_seconds': first_token-loaded,
            'generate_seconds': generated-loaded, 'decode_seconds': decoded-generated, 'audio_seconds': wav.size/RATE,
            'rtf': (decoded-loaded)/(wav.size/RATE), 'maximum_rss_kib': resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
            'wav_sha256': sha256(output), 'reference_sha256': sha256(reference), 'watermarked': True}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    parser.add_argument('--precision', choices=LANGUAGE_GRAPHS)
    parser.add_argument('--wav', type=Path)
    parser.add_argument('--seed', type=int)
    parser.add_argument('--metrics', type=Path)
    options = parser.parse_args()
    if options.precision:
        result = synthesize(options.directory, options.precision, options.wav, options.seed)
    else:
        result = provision(options.directory)
    report = json.dumps(result, indent=2) + '\n'
    if options.metrics:
        options.metrics.write_text(report)
    else:
        print(report, end='')
