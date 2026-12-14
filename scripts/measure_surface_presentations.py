"""Read-only Android SurfaceFlinger QA against saved, exact-layer dumps.

Does not invoke ADB, enable stats, or change display settings; use alongside
device/scene evidence. Math is per presented game SurfaceView, not display Hz.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re

INT64_MAX = 2**63 - 1
SLOW_NS = 50_000_000


def require_layer(layer: str, layers_before: str, layers_after: str) -> None:
    if not re.fullmatch(r"(?:[0-9a-fA-F]+ )?SurfaceView\[[^\]\r\n]+\][^\r\n{}]*#\d+", layer):
        raise ValueError("need an exact SurfaceView layer with trailing identity #ID")
    for listing in (layers_before, layers_after):
        # New OEM SurfaceFlinger wraps each exact name with RequestedLayerState.
        # Keep its owner, timestamp, BLAST suffix, and id intact, not fuzzy-match #ID.
        wrapped = re.compile(r"RequestedLayerState\{" + re.escape(layer) + r" parentId=-?\d+\}")
        if sum(row == layer or wrapped.fullmatch(row) is not None
               for row in listing.splitlines()) != 1:
            raise ValueError("exact game layer must be listed once before and after")


def latency_present_times(dump: str) -> list[int]:
    lines = dump.strip().splitlines()
    if not lines or not re.fullmatch(r"[1-9]\d*", lines[0].strip()):
        raise ValueError("missing SurfaceFlinger latency header")
    result: list[int] = []
    for line in lines[1:]:
        columns = line.split()
        if not columns:
            continue
        if len(columns) != 3 or any(not re.fullmatch(r"-?\d+", col) for col in columns):
            raise ValueError("unexpected SurfaceFlinger latency row")
        _, actual, _ = map(int, columns)
        if 0 < actual < INT64_MAX:
            if result and actual < result[-1]:
                raise ValueError("present times are not chronological")
            if not result or actual != result[-1]:
                result.append(actual)
    if len(result) < 2:
        raise ValueError("layer supplied fewer than two actual present timestamps")
    return result


def latency_delta(before: str, after: str) -> dict:
    baseline = latency_present_times(before)[-1]
    presented = latency_present_times(after)
    later = [p for p in presented if p > baseline]
    if len(later) < 2 or later[-1] - later[0] < 500_000_000:
        raise ValueError("no fresh present sample spanning at least 500 ms")
    # Only compare within the retained ring tail; no cross-capture interval
    # when busy 120 FPS output can overwrite that earlier frame.
    intervals = [b - a for a, b in zip(later, later[1:])]
    return {
        "source": "SurfaceFlinger --latency actual present timestamps",
        "sample_duration_seconds": round(sum(intervals) / 1e9, 3),
        "intervals": len(intervals),
        "mean_presented_fps": round(len(intervals) * 1e9 / sum(intervals), 3),
        "intervals_over_50_ms": sum(t > SLOW_NS for t in intervals),
    }


def stats_layer(dump: str, layer: str) -> tuple[int, dict[int, int]]:
    rows = list(re.finditer(r"^\s*layerName\s*=\s*(\S.*?)\s*$", dump, re.MULTILINE))
    matches = [i for i, row in enumerate(rows) if row.group(1) == layer]
    if len(matches) != 1:
        raise ValueError("exact layer must have one timestats section")
    i = matches[0]
    block = dump[rows[i].end():rows[i + 1].start() if i + 1 < len(rows) else len(dump)]
    frames = re.search(r"^\s*totalFrames\s*=\s*(\d+)\s*$", block, re.MULTILINE)
    hist = re.search(r"^\s*present(?:To|2)[Pp]resent histogram:\s*\n((?:[ \t]*(?:\d+ms=\d+[ \t]*)+\r?\n?)+)",
                     block, re.MULTILINE)
    if not frames or not hist:
        raise ValueError("layer did not provide totalFrames and present-to-present bins")
    bins = [(int(ms), int(count)) for ms, count in re.findall(r"(\d+)ms=(\d+)", hist.group(1))]
    if not bins or len(bins) != len(dict(bins)) or any(ms < 0 or ms > 10_000 for ms, _ in bins):
        raise ValueError("invalid/repeated histogram buckets")
    return int(frames.group(1)), dict(bins)


def stats_delta(before: str, after: str, layer: str) -> dict:
    b_total, b_bins = stats_layer(before, layer)
    a_total, a_bins = stats_layer(after, layer)
    if b_bins.keys() != a_bins.keys():
        raise ValueError("histogram bucket layout changed")
    counts = {ms: a_bins[ms] - b_bins[ms] for ms in a_bins}
    if any(n < 0 for n in counts.values()) or a_total <= b_total:
        raise ValueError("no fresh layer totals, or counters reset")
    n = sum(counts.values())
    weighted_ms = sum(ms * count for ms, count in counts.items())
    if n < 2 or weighted_ms < 500:
        raise ValueError("insufficient reported present intervals")
    return {
        "source": "SurfaceFlinger --timestats present-to-present bucket delta",
        "new_total_frames_counter": a_total - b_total,
        "binned_present_intervals": n,
        "mean_presented_fps_estimate": round(n * 1e3 / weighted_ms, 3),
        "over_50_ms_binned_count": sum(v for ms, v in counts.items() if ms > 50),
        "bin_counts": {ms: counts[ms] for ms in sorted(counts) if counts[ms]},
    }


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=["latency", "timestats"], required=True)
    parser.add_argument("--layer", required=True)
    for field in ("layers-before", "layers-after", "before", "after"):
        parser.add_argument("--" + field, type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        def read(path: Path) -> str:
            # Accept normal adb stdout UTF-8 and old PowerShell's UTF-16 LE.
            if path.stat().st_size > 32 * 1024 * 1024:
                raise ValueError("QA dump exceeds 32 MiB")
            raw = path.read_bytes()
            return raw.decode("utf-16" if raw.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig")

        require_layer(args.layer, read(args.layers_before), read(args.layers_after))
        before, after = read(args.before), read(args.after)
        result = (latency_delta(before, after) if args.mode == "latency"
                  else stats_delta(before, after, args.layer))
    except (OSError, ValueError) as error:
        parser.exit(2, f"Measurement rejected: {error}\n")
    print(json.dumps({"layer": args.layer, **result}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
