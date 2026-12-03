#!/usr/bin/env python3
"""Measure repeated Spanish chapters in one local ZONOS/ZAC session."""
import argparse
from array import array
from hashlib import file_digest, sha256
from io import BytesIO
import json
from pathlib import Path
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


def measure(command, corpus, output):
    base = 'http://127.0.0.1:19791'
    sections = [section for paragraph in corpus.read_text().strip().split('\n\n')
                for section in textwrap.wrap(paragraph, width=235, break_long_words=False, break_on_hyphens=False)]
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
            records, duration = [], 0.0
            audio = output / 'sustained-es.wav'
            with wave.open(str(audio), 'wb') as combined, (output / 'segments.jsonl').open('w', buffering=1) as samples:
                combined.setparams((1, 2, 44100, 0, 'NONE', 'not compressed'))
                for round_number in range(1, 13):
                    for index, section in enumerate(sections):
                        payload = json.dumps({'text': section, 'language': 'es', 'text_normalization': False,
                                              'stream': False, 'format': 'wav', 'seed': 724 + index}).encode()
                        request = Request(base + '/v2/generate', data=payload, headers={'Content-Type': 'application/json'})
                        start = time.monotonic()
                        with urlopen(request, timeout=180) as result:
                            wav = result.read()
                            decoder = result.headers.get('X-Decoder')
                        elapsed = time.monotonic() - start
                        with wave.open(BytesIO(wav), 'rb') as clip:
                            if (clip.getnchannels(), clip.getsampwidth(), clip.getframerate()) != (1, 2, 44100):
                                raise ValueError('Unexpected WAV format')
                            pcm = clip.readframes(clip.getnframes())
                        seconds = len(pcm) / 88200
                        if not pcm or pstdev(array('h', pcm)) < 98:
                            raise ValueError(f'Empty or silent PCM in section {index + 1}')
                        if records:
                            combined.writeframesraw(bytes(2 * int(44100 * .18)))
                        combined.writeframesraw(pcm)
                        point = {'round': round_number, 'section': index + 1, 'decoder': decoder, 'audio_seconds': seconds,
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
                      'rtf': latency / duration, 'segments': len(records), 'first_rss_kib': records[0]['VmRSS'],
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
    args = parser.parse_args()
    command = [str(args.server), str(args.models / 'backbone-ptq.gguf'), '--cpu', '--host', '127.0.0.1',
               '--port', '19791', '--zac', str(args.models / 'zac-keep2.gguf'), '--max', '400', '--batch', '1',
               '--zac-threads', '1', '--tts-default-voices-dir', '']
    measure(command, args.corpus, args.output)
