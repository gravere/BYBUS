"""Offline waveform evidence. Requires numpy/scipy. Never contacts a device.

Each WAV capture must contain one complete playback; feed captures in the
recorded order. This checks audio identity, not same-PID/device provenance.
"""
import argparse
import json
import math
from pathlib import Path

import numpy as np
from scipy import ndimage, signal
from scipy.io import wavfile

RATE = 8000
WINDOW = RATE // 2
MIN_MATCH = 0.62
MIN_MARGIN = 0.18
TIMING_TOLERANCE = RATE // 500
BAND = signal.butter(4, [180, 3500], btype="bandpass", fs=RATE, output="sos")


def read(path):
    sample_rate, pcm = wavfile.read(path)
    if sample_rate < 8000 or not 1 <= len(pcm) / sample_rate <= 90:
        raise ValueError("WAV must be 1–90 seconds at 8 kHz or above")
    audio = pcm.astype(float)
    if audio.ndim == 2:
        audio = audio.mean(axis=1)
    divisor = math.gcd(sample_rate, RATE)
    return signal.sosfilt(BAND, signal.resample_poly(audio, RATE // divisor, sample_rate // divisor))


def fingerprint(ref):
    starts = list(range(0, len(ref) - WINDOW + 1, WINDOW // 4))
    level = {offset: float(np.linalg.norm(ref[offset:offset + WINDOW])) for offset in starts}
    result = []
    for offset in sorted(starts, key=level.get, reverse=True):
        if level[offset] > 1e-8 and all(abs(offset - other) >= WINDOW for other in result):
            result.append(offset)
            if len(result) == 3:
                return sorted(result)
    raise ValueError("reference needs at least three nonoverlapping audible half-seconds")


def aligned_score(capture, reference, offsets):
    if len(capture) < WINDOW or not np.all(np.isfinite(capture)):
        raise ValueError("invalid mono PCM")
    sums = np.cumsum(np.r_[0., capture * capture])
    energy = np.sqrt(np.maximum(sums[WINDOW:] - sums[:-WINDOW], 0.))
    # Align all three fingerprints to the same playback start. Independent
    # maxima could pull different windows from unrelated speech or repetitions.
    count = len(energy) - (offsets[-1] - offsets[0])
    if count <= 0:
        return {"median": 0., "minimum": 0., "offset_seconds": None}
    traces = []
    for offset in offsets:
        pattern = reference[offset:offset + WINDOW]
        corr = signal.correlate(capture, pattern, mode="valid", method="fft")
        denom = np.linalg.norm(pattern) * energy
        v = np.divide(corr, denom, out=np.zeros_like(corr), where=denom > 1e-8)
        # Allow at most 2 ms of recorder/resampler drift per window.
        v = ndimage.maximum_filter1d(v, size=2 * TIMING_TOLERANCE + 1)
        s = offset - offsets[0]
        traces.append(np.clip(v[s:s + count], -1, 1))
    scores = np.stack(traces)
    med = np.median(scores, axis=0)
    minimum = np.min(scores, axis=0)
    i = int(np.argmax(minimum))
    return {"median": round(float(med[i]), 4), "minimum": round(float(minimum[i]), 4),
            "offset_seconds": round((i - offsets[0]) / RATE, 4)}


def classify(scores):
    stock, mod = scores["stock"]["minimum"], scores["mod"]["minimum"]
    if min(stock, mod) >= MIN_MATCH or max(stock, mod) < MIN_MATCH or abs(stock - mod) < MIN_MARGIN:
        return "unconfirmed"
    return "stock" if stock > mod else "mod"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stock", required=True, type=Path)
    parser.add_argument("--mod", required=True, type=Path)
    parser.add_argument("--expect", required=True, help="sequence of stock/mod (e.g. stock,mod,stock)")
    parser.add_argument("capture", nargs="+", type=Path)
    args = parser.parse_args()
    expected = args.expect.split(",")
    if len(expected) != len(args.capture) or not set(expected) <= {"stock", "mod"}:
        parser.error("--expect must specify stock or mod for each capture")
    refs = {name: read(getattr(args, name)) for name in ("stock", "mod")}
    windows = {name: fingerprint(ref) for name, ref in refs.items()}
    rows = []
    for path, wanted in zip(args.capture, expected):
        capture = read(path)
        scores = {name: aligned_score(capture, ref, windows[name]) for name, ref in refs.items()}
        rows.append({"capture": path.name, "expected": wanted, "observed": classify(scores), "scores": scores})
    passed = all(row["observed"] == row["expected"] for row in rows)
    print(json.dumps({"waveform_sequence_matches": passed, "checks_device_process": False,
                      "captures": rows}, indent=2))
    return 0 if passed else 1


if __name__ == "__main__":
    raise SystemExit(main())
