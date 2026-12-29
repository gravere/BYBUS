"""Refresh Android effect lookup hints from a local, installed Unity cache.

Usage: python scripts/index-particle-sheets.py path/to/files/UnityCache/Shared
Requires UnityPy. This is an offline maintainer tool, not an app build step.
The output contains only address digests and cache group identifiers. At runtime
the device must independently prove asset ownership from the current bundle.
"""
import argparse
import gc
import hashlib
from pathlib import Path
import re

import UnityPy

DEST = Path(__file__).resolve().parents[1] / "app/src/main/resources/mods/particle-sheets.tsv"


def names(path):
    env = UnityPy.load(str(path))
    if not any(obj.type.name == "ParticleSystem" for obj in env.objects):
        return set()
    return {name for name, asset in env.container.items()
            if name.startswith("Assets/Prefab/Effect/PC/") and name.endswith(".prefab")
            and asset.type.name == "GameObject"}


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("root", type=Path)
    args.add_argument("--output", type=Path, default=DEST)
    options = args.parse_args()
    UnityPy.config.FALLBACK_UNITY_VERSION = "2022.3.21f1"
    rows = set()
    for i, path in enumerate(sorted(options.root.glob("*/*/__data"))):
        owner = path.parent.parent.name
        if not re.fullmatch("[0-9a-f]{32}", owner) or path.is_symlink():
            continue
        # Skip very large/non-rendering bundles, ineligible in the mobile loader.
        if path.stat().st_size > 32 * 1024 * 1024:
            continue
        for name in names(path):
            rows.add(hashlib.sha256(name.encode()).hexdigest()[:16] + "\t" + owner + "\n")
        if i % 16 == 0:
            gc.collect()
    if not rows:
        raise SystemExit("No eligible visual assets found")
    options.output.parent.mkdir(parents=True, exist_ok=True)
    options.output.write_bytes("".join(sorted(rows)).encode("ascii"))
    print(f"Indexed {len(rows)} visual addresses")


if __name__ == "__main__":
    main()
