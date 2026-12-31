"""Create a byte-range index for two verified versions of the same original game split.

Only offsets, lengths and hashes enter the catalog. No APK content is redistributed.
Run for a new release after verifying the full APK set and updating its size and SHA-256.
"""
import argparse
import hashlib
import json
import mmap
import re
from pathlib import Path
import struct
import zipfile

MAX_RANGES = 256
MIN_SAVING = 128 * 1024


def data_start(data, entry):
    offset = entry.header_offset
    if data[offset:offset + 4] != b'PK\x03\x04':
        raise ValueError('invalid local header')
    name, extra = struct.unpack_from('<HH', data, offset + 26)
    return offset + 30 + name + extra


def copies(old, new, before, after):
    # Compressed members can move. Index by content hints and name, but always compare raw bytes.
    indexed = {(e.CRC, e.compress_size): e for e in before.infolist()}
    result = []

    def match(src, dest, length):
        if length <= 0:
            return
        if old[src:src + length] != new[dest:dest + length]:
            if length > 8192:
                half = length // 2
                match(src, dest, half)
                match(src + half, dest + half, length - half)
            return
        if result and result[-1][0] + result[-1][2] == src and result[-1][1] + result[-1][2] == dest:
            result[-1][2] += length
        else:
            result.append([src, dest, length])

    for entry in sorted(after.infolist(), key=lambda e: e.header_offset):
        prior = indexed.get((entry.CRC, entry.compress_size), before.NameToInfo.get(entry.filename))
        if prior is None:
            continue
        x, y = data_start(old, prior), data_start(new, entry)
        if x - prior.header_offset == y - entry.header_offset:
            match(prior.header_offset, entry.header_offset, y - entry.header_offset)
        match(x, y, min(prior.compress_size, entry.compress_size))

    # Each island saved adds up to one more HTTP range. Keep the largest contiguous spans.
    groups = []
    for src, dest, length in result:
        if groups and groups[-1][0] == dest:
            groups[-1][0] += length
            groups[-1][1] += length
            groups[-1][2].append([src, dest, length])
        else:
            groups.append([dest + length, length, [[src, dest, length]]])
    limit = min(MAX_RANGES - 1, max(1, len(new) // (4 * 1024 * 1024)))
    largest = sorted(groups, key=lambda g: -g[1])[:limit]
    return [part for _, n, parts in sorted(largest) if n >= MIN_SAVING for part in parts]


def build(catalog, base_code, split, previous, target, android_pot=False):
    root = json.loads(catalog.read_text(encoding='utf-8'))
    doc = root['androidPot'] if android_pot else root
    if android_pot and (doc.get('mirror') != 'AndroidPot' or doc.get('package') != root.get('package')):
        raise ValueError('not an AndroidPot release of the same package')
    if not 0 < base_code < doc['versionCode']:
        raise ValueError('need an older version')
    item, = [row for row in doc['parts'] if row['split'] == split]
    with previous.open('rb') as a, target.open('rb') as b, zipfile.ZipFile(a) as before, zipfile.ZipFile(b) as after, \
            mmap.mmap(a.fileno(), 0, access=mmap.ACCESS_READ) as old, mmap.mmap(b.fileno(), 0, access=mmap.ACCESS_READ) as new:
        if item['size'] != len(new) or hashlib.sha256(new).hexdigest() != item['sha256']:
            raise ValueError('wrong target')
        spans = copies(old, new, before, after)
        reused = sum(row[2] for row in spans)
        if not spans or len(spans) > 1024 or reused < len(new) // 10:
            raise ValueError('no worthwhile delta')
        item['reuse'] = dict(versionCode=base_code, size=len(old), sha256=hashlib.sha256(old).hexdigest(), copy=spans)
        print(f'{split}: {len(spans)} spans, reuse {reused}, download {len(new)-reused}')
    # One line per span keeps even a large readable index inside the metadata limit.
    result = json.dumps(root, indent=2)
    result = re.sub(r'\[\s+(\d+),\s+(\d+),\s+(\d+)\s+\]', r'[\1,\2,\3]', result)
    if len(result.encode()) + 1 > 32768:
        raise ValueError('catalog exceeds the Android reader limit')
    catalog.write_text(result + '\n', encoding='utf-8', newline='\n')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--android-pot', action='store_true', help='update only the verified androidPot set')
    parser.add_argument('catalog', type=Path)
    parser.add_argument('base_code', type=int)
    parser.add_argument('split')
    parser.add_argument('previous', type=Path)
    parser.add_argument('target', type=Path)
    build(**vars(parser.parse_args()))
