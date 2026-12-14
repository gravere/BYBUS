"""Read-only audit of a named voice sample in a qualified split FMOD bank pair.

Reads a narrow RIFF/FEV bank layout only. Never writes banks, audio or saves.
Report a GUID only if each link is unique and the event is indexed by the bank.
"""
from __future__ import annotations

import argparse
import json
import struct
import uuid
from pathlib import Path

MAX_BANK = 128 * 1024 * 1024


def read_bank(path: Path) -> bytes:
    if not 12 <= path.stat().st_size <= MAX_BANK:
        raise ValueError("bank size outside audit budget")
    data = path.read_bytes()
    if len(data) > MAX_BANK or data[:4] != b"RIFF" or data[8:12] != b"FEV ":
        raise ValueError("unsupported bank container")
    if struct.unpack_from("<I", data, 4)[0] != len(data) - 8:
        raise ValueError("invalid RIFF extent")
    return data


def children(data: bytes, begin: int, end: int, depth: int = 0):
    if depth > 8:
        raise ValueError("bank nesting outside audit budget")
    while begin < end:
        if begin + 8 > end:
            raise ValueError("truncated RIFF chunk")
        label, size = struct.unpack_from("<4sI", data, begin)
        start = begin + 8
        stop = start + size
        begin = stop + (size & 1)
        if begin > end:
            raise ValueError("invalid RIFF chunk extent")
        yield label, start, stop
        if label == b"LIST":
            if size < 4:
                raise ValueError("missing LIST type")
            yield from children(data, start + 4, stop, depth + 1)


def one(items, stage: str):
    items = list(items)
    if len(items) != 1:
        raise ValueError(f"{stage}: expected one match, found {len(items)}")
    return items[0]


def rows(data: bytes, kind: bytes):
    return [data[a:b] for k, a, b in children(data, 12, len(data)) if k == kind]


def fsb(data: bytes) -> tuple[int, int]:
    if data[:4] == b"FSB5":
        return 0, len(data)
    # The supported split sample bank contains one FSB5 inside SND, following
    # eight prefix bytes. Do not scan compressed audio for header magic.
    return one(((a + 8, b) for k, a, b in children(data, 12, len(data))
                if k == b"SND " and b - a >= 68 and data[a + 8:a + 12] == b"FSB5"),
               "FSB5 sample stream")


def fsb_header(data: bytes) -> tuple[int, int, int]:
    pos, limit = fsb(data)
    if limit - pos < 60:
        raise ValueError("truncated FSB5 header")
    version, count, headers, names, payload = struct.unpack_from("<5I", data, pos + 4)
    if version != 1 or not 0 < count <= 4096:
        raise ValueError("unsupported FSB5 stream")
    base = pos + 60 + headers
    if base + names + payload > limit:
        raise ValueError("invalid FSB5 extent")
    return count, base, names


def wav_index(data: bytes, name: str) -> int:
    count, base, names = fsb_header(data)
    if names < count * 4:
        raise ValueError("FSB5 name table absent; a verified named FSB is required")
    end = base + names
    result = []
    exact = name.encode("ascii")
    for i in range(count):
        rel = struct.unpack_from("<I", data, base + i * 4)[0]
        if not count * 4 <= rel < names:
            raise ValueError("invalid FSB5 name offset")
        null = data.find(b"\0", base + rel, end)
        if null < 0:
            raise ValueError("unterminated FSB5 name")
        if data[base + rel:null] == exact:
            result.append(i)
    return one(result, "named sample")


def map_voice(metadata: bytes, assets: bytes, name: str, named_fsb: bytes | None = None) -> dict:
    if named_fsb is not None and fsb_header(named_fsb)[0] != fsb_header(assets)[0]:
        raise ValueError("name reference and asset sample counts differ")
    idx = wav_index(named_fsb if named_fsb is not None else assets, name)
    wave = one((w[:16] for w in rows(assets, b"WAV ")
                if len(w) == 30 and struct.unpack_from("<I", w, 22)[0] == idx), "voice wave")
    instrument = one((w[:16] for w in rows(metadata, b"WAIB")
                      if len(w) == 32 and w[16:32] == wave), "voice instrument")
    timeline = one((w[:16] for w in rows(metadata, b"TLNB")
                    if len(w) >= 38 and w[22:38] == instrument), "voice timeline")
    event = one((w[:16] for w in rows(metadata, b"EVTB")
                 if len(w) >= 48 and w[32:48] == timeline), "voice event")
    index = one(rows(metadata, b"HASH"), "event index")
    if len(index) < 4 or (len(index) - 4) % 20:
        raise ValueError("unsupported event index")
    one((offset for offset in range(4, len(index), 20)
         if index[offset:offset + 16] == event), "indexed event")
    bank = one(rows(metadata, b"BNKI"), "metadata bank ID")
    if len(bank) != 32:
        raise ValueError("unsupported bank ID")
    return {"sample": name, "fsb_index_zero_based": idx, "wave": str(uuid.UUID(bytes_le=wave)),
            "event": str(uuid.UUID(bytes_le=event)), "bank": str(uuid.UUID(bytes_le=bank[:16]))}


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("metadata", type=Path)
    p.add_argument("samples", type=Path)
    p.add_argument("name")
    p.add_argument("--named-fsb", type=Path,
                   help="independently verified named FSB5 with the same sample indexing")
    args = p.parse_args()
    if args.named_fsb and not 60 <= args.named_fsb.stat().st_size <= MAX_BANK:
        p.error("name reference size outside audit budget")
    named = args.named_fsb.read_bytes() if args.named_fsb else None
    print(json.dumps(map_voice(read_bank(args.metadata), read_bank(args.samples), args.name, named)))
