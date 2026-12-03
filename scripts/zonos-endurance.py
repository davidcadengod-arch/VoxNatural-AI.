#!/usr/bin/env python3
"""Measure repeated Spanish chapters in one local ZONOS/ZAC session."""
import argparse
from array import array
from hashlib import file_digest, sha256
from io import BytesIO
import json
from pathlib import Path
import re
from statistics import pstdev
import subprocess
import textwrap
import time
from urllib.error import URLError
from urllib.request import Request, urlopen
import wave


def memory_kib(pid):
    status = Path(f'/proc/{pid}/status').read_text().splitlines()
    return {row.split(':')[0]: int(row.split()[1]) for row in status if row.startswith(('VmRSS:', 'VmHWM:'))}


def section_text(text):
    for paragraph in text.strip().split('\n\n'):
        sentences = re.split(r'(?<=[.!?…])\s+', paragraph.strip())
        pending = ''
        for sentence in sentences:
            joined = f'{pending} {sentence}'.strip()
            if pending and len(joined) > 210:
                yield pending
                pending = ''
            if len(sentence) > 210:
                yield from textwrap.wrap(sentence, width=210, break_long_words=False, break_on_hyphens=False)
            else:
                pending = f'{pending} {sentence}'.strip()
        if pending:
            yield pending


def generate(base, section, seed, decoder=None):
    payload = json.dumps({'text': section, 'language': 'es', 'text_normalization': False,
                          'stream': False, 'format': 'wav', 'seed': seed, 'decoder': decoder}).encode()
    request = Request(base + '/v2/generate', data=payload, headers={'Content-Type': 'application/json'})
    with urlopen(request, timeout=180) as response:
        wav = response.read()
        decoder = response.headers.get('X-Decoder')
    with wave.open(BytesIO(wav), 'rb') as clip:
        if (clip.getnchannels(), clip.getsampwidth(), clip.getframerate()) != (1, 2, 44100):
            raise ValueError('Unexpected WAV format')
        pcm = clip.readframes(clip.getnframes())
    return wav, pcm, decoder


def diagnose(base, sections, output):
    cases = [('clinical', sections[10], 734), ('narrative', sections[6], 730), ('control', sections[0], 724)]
    parts = re.split(r'(?<=[.!?…])\s+', sections[10])
    records = []
    for name, text, seed in cases:
        for decoder in ('keep2_plain', 'full_mr'):
            records.append(record_probe(base, output, name, text, seed, decoder))
    for index, text in enumerate(parts, 1):
        records.append(record_probe(base, output, f'clinical-sentence-{index}', text, 734, 'keep2_plain'))
    (output / 'diagnosis.json').write_text(json.dumps(records, ensure_ascii=False, indent=2) + '\n')


def record_probe(base, output, name, text, seed, decoder):
    start = time.monotonic()
    wav, pcm, actual = generate(base, text, seed, decoder)
    if actual != decoder:
        raise ValueError(f'Requested {decoder}, received {actual}')
    path = output / f'{name}-{decoder}.wav'
    path.write_bytes(wav)
    samples = array('h', pcm)
    record = {'case': name, 'filename': path.name, 'text': text, 'seed': seed, 'decoder': decoder,
              'duration_seconds': len(pcm) / 88200, 'peak_pcm': max(map(abs, samples), default=0),
              'synthesis_seconds': time.monotonic() - start, 'sha256': sha256(wav).hexdigest()}
    print(json.dumps(record, ensure_ascii=False), flush=True)
    return record


def measure(command, corpus, output, diagnostic):
    base = 'http://127.0.0.1:19791'
    sections = list(section_text(corpus.read_text()))
    if not sections:
        raise ValueError('The endurance corpus is empty')
    output.mkdir(parents=True, exist_ok=True)
    (output / 'sections.json').write_text(json.dumps(sections, ensure_ascii=False, indent=2) + '\n')

    with (output / 'server.log').open('w') as log, subprocess.Popen(command, stdout=log, stderr=log) as server:
        try:
            started = time.monotonic()
            for _ in range(90):
                if server.poll() is not None:
                    raise RuntimeError('The ZONOS server exited during initialization')
                try:
                    with urlopen(base + '/v2/capabilities', timeout=2) as response:
                        (output / 'capabilities.json').write_bytes(response.read())
                    break
                except (URLError, TimeoutError):
                    time.sleep(1)
            else:
                raise TimeoutError('The local server did not initialize')
            load_seconds = time.monotonic() - started
            if diagnostic:
                diagnose(base, sections, output)
                return
            records, duration, retries = [], 0.0, 0
            audio = output / 'sustained-es.wav'
            with wave.open(str(audio), 'wb') as combined, (output / 'segments.jsonl').open('w', buffering=1) as samples:
                combined.setparams((1, 2, 44100, 0, 'NONE', 'not compressed'))
                for round_number in range(1, 13):
                    for index, section in enumerate(sections):
                        start = time.monotonic()
                        for attempt in range(3):
                            seed = 724 + index + 1000 * attempt
                            wav, pcm, decoder = generate(base, section, seed)
                            if pcm and pstdev(array('h', pcm)) >= 98:
                                break
                            print(f'Silent output at round {round_number}, section {index + 1}, seed {seed}', flush=True)
                            (output / f'silent-{round_number}-{index + 1}-{attempt}.wav').write_bytes(wav)
                        else:
                            raise ValueError(f'No usable signal after three trials in section {index + 1}')
                        retries += attempt
                        elapsed = time.monotonic() - start
                        seconds = len(pcm) / 88200
                        if records:
                            combined.writeframesraw(bytes(2 * int(44100 * .18)))
                        combined.writeframesraw(pcm)
                        point = {'round': round_number, 'section': index + 1, 'seed': seed, 'retries': attempt,
                                 'decoder': decoder, 'audio_seconds': seconds,
                                 'synthesis_seconds': elapsed, 'wav_sha256': sha256(wav).hexdigest(), **memory_kib(server.pid)}
                        records.append(point)
                        samples.write(json.dumps(point) + '\n')
                        duration += seconds
                    print(f'Round {round_number}: {duration:.2f} s of verified audio', flush=True)
                    if duration >= 600:
                        break
            if duration < 600:
                raise RuntimeError(f'Generated only {duration:.2f} s in 12 rounds')
            with audio.open('rb') as file:
                digest = file_digest(file, 'sha256').hexdigest()
            latency = sum(p['synthesis_seconds'] for p in records)
            report = {'language': 'es', 'text_normalization': False, 'load_seconds': load_seconds,
                      'audio_seconds_before_joins': duration, 'synthesis_seconds': latency,
                      'rtf': latency / duration, 'segments': len(records), 'retries': retries,
                      'first_rss_kib': records[0]['VmRSS'],
                      'last_rss_kib': records[-1]['VmRSS'], 'peak_rss_kib': max(p['VmHWM'] for p in records),
                      'corpus_sha256': sha256(corpus.read_bytes()).hexdigest(), 'wav_sha256': digest}
            (output / 'report.json').write_text(json.dumps(report, indent=2) + '\n')
            print(json.dumps(report, indent=2))
        finally:
            server.terminate()
            try:
                server.wait(timeout=10)
            except subprocess.TimeoutExpired:
                server.kill()
                server.wait()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('server', type=Path)
    parser.add_argument('models', type=Path)
    parser.add_argument('corpus', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--diagnose', action='store_true')
    args = parser.parse_args()
    command = [str(args.server), str(args.models / 'backbone-ptq.gguf'), '--cpu', '--host', '127.0.0.1',
               '--port', '19791', '--zac', str(args.models / 'zac-keep2.gguf'), '--max', '400', '--batch', '1',
               '--zac-threads', '1', '--tts-default-voices-dir', '']
    if args.diagnose:
        command += ['--zac', str(args.models / 'zac.gguf')]
    measure(command, args.corpus, args.output, args.diagnose)
