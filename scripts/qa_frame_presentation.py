"""Read-only same-layer QA for BYBUS's foreground Unity game on an authorized ADB device.

Does not open, touch, or reconfigure the game/device. CSV/video screen capture,
application FPS, display refresh and actual surface presentation are not conflated.
"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import shlex
import statistics
import subprocess
import time
from typing import Callable

from measure_surface_presentations import latency_delta, latency_present_times, require_layer

ADB_SHELL_TIMEOUT_S = 12
MAX_REPLY_CHARS = 2_000_000
MIN_PUBLIC_SURFACE_PRESENTATION_SDK = 3700002
OWNER_PACKAGE = "io.github.gravere.bybus"
GAME_PACKAGE = "com.ProjectMoon.LimbusCompany"
GAME_ACTIVITY = GAME_PACKAGE + ".LimbusCompanyActivity"
EXPECTED_LAYER = re.compile(
    r"(?:[0-9a-fA-F]+ )?SurfaceView\[" + re.escape(GAME_PACKAGE + "/" + GAME_ACTIVITY) +
    r"\](?:@\d+)?\(BLAST\)[^\r\n{}]*#\d+"
)
WRAPPED = re.compile(
    r"RequestedLayerState\{(?P<name>.*?) parentId=-?\d+(?: [a-zA-Z]+=-?\d+)*\}"
)
TOP_ACTIVITY = re.compile(
    r"\b(?:topResumedActivity|mResumedActivity)\s*[:=]\s*ActivityRecord\{"
    r"(?P<record>[0-9a-fA-F]+)\s+u\d+\s+(?P<component>\S+)\s+t(?P<task>\d+)\b"
)


def sdk_gate(major_wire: str, full_wire: str) -> dict:
    major_wire, full_wire = major_wire.strip(), full_wire.strip()
    if not re.fullmatch(r"\d{1,3}", major_wire) or not 1 <= int(major_wire) < 100:
        raise ValueError("Android SDK property is invalid")
    major = int(major_wire)
    full = None
    if re.fullmatch(r"\d{1,3}\.\d{1,5}", full_wire):
        a, b = map(int, full_wire.split("."))
        full = a * 100_000 + b
    elif re.fullmatch(r"\d{6,8}", full_wire):
        full = int(full_wire)
    if full is not None and full // 100_000 != major:
        raise ValueError("Android major and full SDK properties disagree")
    gate = ("below_minimum" if major < 37 else "not_reported") if full is None else (
        "below_minimum" if full < MIN_PUBLIC_SURFACE_PRESENTATION_SDK else "meets_minimum_not_runtime_tested"
    )
    return {"sdk": major, "sdk_full_property": full_wire or None, "sdk_full": full,
            "bybus_public_present_api_gate": gate}


def resumed_game(lines: str) -> tuple[str, str, int]:
    # Some systems repeat the same top record in multiple summaries; fail on
    # multiple distinct resumed activities rather than picking a first result.
    matches = {(m["record"], m["component"], int(m["task"])) for m in TOP_ACTIVITY.finditer(lines)}
    if len(matches) != 1:
        raise ValueError("a unique resumed activity is not established")
    record, component, task = next(iter(matches))
    if not re.fullmatch(re.escape(OWNER_PACKAGE) +
                        r"/(?:com\.lody\.virtual\.client\.stub|\.com\.lody\.virtual\.client\.stub)"
                        r"\.ShadowActivity\$[A-Za-z0-9]+", component):
        raise ValueError("BYBUS game is not the resumed activity")
    return record, component, task


def exact_game_layer(lines: str, preferred: str | None = None) -> str:
    layers = []
    for row in lines.splitlines():
        wrapped = WRAPPED.fullmatch(row)
        name = wrapped["name"] if wrapped else row
        if EXPECTED_LAYER.fullmatch(name) and (preferred is None or preferred == name):
            layers.append(name)
    if len(layers) != 1:
        raise ValueError("a unique game Unity BLAST layer is not established")
    return layers[0]


def adb_shell(adb: str, port: int, serial: str) -> Callable[..., str]:
    base = [adb, "-P", str(port), "-s", serial, "shell"]

    def execute(*args: str) -> str:
        # adb shell concatenates Windows argv; remote shell quoting is still
        # necessary for literal spaces, brackets and parenthesized layer names.
        remote = shlex.join(args)
        result = subprocess.run([*base, remote], capture_output=True, check=False,
                                text=True, encoding="utf-8", errors="strict",
                                timeout=ADB_SHELL_TIMEOUT_S)
        if result.returncode or len(result.stdout) > MAX_REPLY_CHARS:
            raise ValueError("ADB query failed or its result was too large")
        return result.stdout

    return execute


def measure(shell: Callable[..., str], count: int, pause: float, preferred: str | None = None,
            wait: Callable[[float], None] = time.sleep) -> dict:
    if not 1 <= count <= 10 or not 0.75 <= pause <= 15:
        raise ValueError("sample count or interval out of bounds")
    sdk = sdk_gate(shell("getprop", "ro.build.version.sdk"), shell("getprop", "ro.build.version.sdk_full"))
    activity = resumed_game(shell("dumpsys", "activity", "activities"))
    before_list = shell("dumpsys", "SurfaceFlinger", "--list")
    layer = exact_game_layer(before_list, preferred)
    previous = shell("dumpsys", "SurfaceFlinger", "--latency", layer)
    result = []
    for _ in range(count):
        wait(pause)
        listing = shell("dumpsys", "SurfaceFlinger", "--list")
        require_layer(layer, before_list, listing)
        now = shell("dumpsys", "SurfaceFlinger", "--latency", layer)
        if resumed_game(shell("dumpsys", "activity", "activities")) != activity:
            raise ValueError("foreground game activity changed during the sample")
        interval = latency_delta(previous, now)
        earlier = latency_present_times(previous)[-1]
        fresh = [stamp for stamp in latency_present_times(now) if stamp > earlier]
        interval["actual_present_times_ns"] = fresh
        interval["dump_display_period_ns"] = int(now.strip().splitlines()[0])
        interval["observed_at_utc"] = datetime.now(timezone.utc).isoformat(timespec="milliseconds")
        result.append(interval)
        previous = now
    return {"purpose": "external ADB QA; not an APK overlay acceptance test",
            "layer": layer, "resumed_activity": activity[1], "samples": result,
            "median_sample_fps": round(statistics.median(
                sample["mean_presented_fps"] for sample in result), 3),
            "coverage": "non-overlapping available frame ring tails; gaps between samples possible",
            **sdk}


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb", help="ADB executable path")
    parser.add_argument("--port", type=int, default=5037, help="existing local ADB server port")
    parser.add_argument("--serial", required=True, help="exact already-authorized device identifier")
    parser.add_argument("--count", type=int, default=3)
    parser.add_argument("--pause", type=float, default=2.5, help="seconds between samples")
    parser.add_argument("--layer", help="optional exact input if multiple candidates exist")
    parser.add_argument("--report", type=Path, help="new UTF-8 JSON report, never overwrite")
    args = parser.parse_args(argv)
    try:
        if not 1 <= args.port <= 65535 or not re.fullmatch(r"[A-Za-z0-9_.:\[\]%-]{1,128}", args.serial):
            raise ValueError("invalid ADB server port or device serial")
        report = measure(adb_shell(args.adb, args.port, args.serial), args.count, args.pause, args.layer)
        wire = json.dumps(report, ensure_ascii=False, indent=2)
        if args.report:
            with args.report.open("x", encoding="utf-8") as stream:
                stream.write(wire + "\n")
        print(wire)
    except (OSError, ValueError, subprocess.TimeoutExpired) as exc:
        parser.exit(2, f"Measurement rejected: {exc}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
