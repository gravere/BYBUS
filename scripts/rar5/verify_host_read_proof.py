"""Developer read-only SHA-256 proof for an owned archive and its independent member ledger."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import subprocess


def hash_file(path):
    h = sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("exe", "archive", "reference", "output"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    expected = json.loads(args.reference.read_text(encoding="utf-8"))
    source_digest = hash_file(args.archive)
    if source_digest != expected["sourceSha256"]:
        raise ValueError("archive does not match the trusted source ledger")
    seen = []
    names = []
    directories = 0
    with args.archive.open("rb") as source, subprocess.Popen(
        [str(args.exe.resolve())], stdin=source, stdout=subprocess.PIPE
    ) as proc:
        pipe = proc.stdout

        def read(count):
            value = pipe.read(count)
            if len(value) != count:
                raise ValueError("incomplete decoder proof stream")
            return value

        def number():
            return int.from_bytes(read(8), "little")

        while True:
            tag = read(1)
            if tag == b"Z":
                if pipe.read(1):
                    raise ValueError("bytes after proof end")
                break
            if tag != b"B":
                raise ValueError("missing member start")
            n = number()
            size = number()
            directory = read(1)
            if not 1 <= n <= 1025 or directory not in (b"\0", b"\1") or size > 256 * 1024 * 1024:
                raise ValueError("invalid member proof metadata")
            name = read(n).decode("utf-8", "strict")
            h = sha256()
            count = 0
            while (tag := read(1)) != b"E":
                if tag != b"D":
                    raise ValueError("invalid payload frame")
                n = number()
                if not 0 < n <= min(size - count, 65536):
                    raise ValueError("payload length exceeded declared entry limit")
                h.update(read(n))
                count += n
            if count != size:
                raise ValueError("payload length did not match declared entry size")
            if directory == b"\1":
                directories += 1
            else:
                names.append(name)
                seen.append({"member": len(seen), "bytes": size, "sha256": h.hexdigest()})
        if proc.wait(timeout=10):
            raise ValueError("decoder did not finish cleanly")

    if seen != expected["verified"]:
        raise ValueError("original archive decoding disagrees with independent payload hashes")
    proof = {
        "scope": "libarchive 3.8.11 BYBUS read-only native core, host only",
        "sourceSha256": source_digest,
        "directories": directories,
        "expandedBytes": sum(member["bytes"] for member in seen),
        "verified": seen,
        "verifiedPaths": names,
    }
    args.output.write_text(json.dumps(proof, indent=2) + "\n", encoding="utf-8")
    print("verified files:", len(seen), "directories:", directories, "bytes:", proof["expandedBytes"])


if __name__ == "__main__":
    main()
