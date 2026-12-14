#!/usr/bin/env python3
"""Create original BYBUS import/negative-activation QA audio; never touches a game."""
import argparse
import hashlib
import io
import json
import struct
import wave
import zipfile
from pathlib import Path

RATE = 48000
FORMAT = 'pcm16-mono-48khz'


def tone(position, hz):
    phase = position * hz % RATE
    return RATE - 4 * abs(phase - RATE // 2)


def envelope(position, length, attack, release):
    return min(1024, position * 1024 // attack, (length - position - 1) * 1024 // release)


def wav_bytes(samples):
    out = io.BytesIO()
    with wave.open(out, 'wb') as f:
        f.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
        f.writeframes(b''.join(struct.pack('<h', x) for x in samples))
    return out.getvalue()


def make_sfx():
    # Three isolated, downward-pitched short pips, with audible gaps.
    samples = [0] * (RATE * 6 // 5)
    for start_ms, hz in ((50, 1260), (260, 840), (505, 500)):
        start, length = start_ms * RATE // 1000, RATE * 105 // 1000
        for i in range(length):
            samples[start + i] = tone(i, hz) * envelope(i, length, 240, 3840) * 11500 // (RATE * 1024)
    return wav_bytes(samples)


def make_bgm():
    # Six seconds of a repeating original two-voice motif, not a target event.
    sequence = [(220, 523), (220, 587), (247, 659), (247, 523), (196, 392), (196, 494),
                (220, 587), (220, 523), (165, 440), (165, 494), (196, 523), (220, 659)]
    length = RATE // 2
    samples = []
    for bass, lead in sequence:
        for i in range(length):
            l = tone(i, lead) * envelope(i, length, 360, 4500) * 8000
            b = tone(i, bass) * envelope(i, length, 2400, 8500) * 5400
            samples.append((l + b) // (RATE * 1024))
    return wav_bytes(samples)


def create(output):
    output.mkdir(parents=True, exist_ok=True)
    report = {}
    for kind, data in (('sfx', make_sfx()), ('bgm', make_bgm())):
        basename = f'bybus-qa-original-{kind}'
        entry = f'Sound/qa/original_{kind}.wav'
        archive = output / f'{basename}.zip'
        # Stable header and stored payload make this reproducible across zlib versions.
        with zipfile.ZipFile(archive, 'w') as z:
            item = zipfile.ZipInfo(entry)
            item.create_system = 0
            z.writestr(item, data)
        (output / f'{basename}.wav').write_bytes(data)
        with wave.open(io.BytesIO(data)) as f:
            report[kind] = {'archive': archive.name, 'entry': entry, 'format': FORMAT,
                            'frames': f.getnframes(), 'sha256': hashlib.sha256(data).hexdigest(),
                            'archive_sha256': hashlib.sha256(archive.read_bytes()).hexdigest(),
                            'intent': 'import and unsupported activation only; not a stock FMOD event'}
    (output / 'bybus-qa-original-audio.json').write_text(
        json.dumps(report, sort_keys=True, indent=2) + '\n', encoding='utf-8')
    return report


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, help='separate evidence/output directory')
    args = parser.parse_args()
    print(json.dumps(create(args.output), sort_keys=True, indent=2))
