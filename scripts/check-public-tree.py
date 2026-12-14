#!/usr/bin/env python3
"""Reject local collaboration files in a staged or committed Git tree."""

import argparse
import fnmatch
import re
import subprocess
import sys
from pathlib import PurePosixPath


MARKER = "# Local collaboration and private working records"
ALWAYS_PRIVATE = (
    "AGENTS.md", "AGENTS.override.md", "CLAUDE.md", "GEMINI.md",
    "local.properties", ".env", ".env.*", "*.jks", "*.keystore", "keystore.properties",
    "*.pem", "*.key", "*.p12", "*.pfx", "signing/", "google-services.json",
    ".cursorrules", ".codex/", ".claude/", ".agents/", ".private/", ".local/",
)


# Match only high-confidence values. Never include matched contents in CI output.
SENSITIVE = re.compile(
    rb"-----BEGIN (?:[A-Z0-9-]+ )*PRIVATE KEY-----"
    rb"|gh[pousr]_[a-zA-Z0-9]{30,}|github_pat_[a-zA-Z0-9_]{40,}"
    rb"|(?:AKIA|ASIA)[A-Z0-9]{16}|AIza[A-Za-z0-9_-]{35}"
    rb"|sk-(?:proj-|ant-)[A-Za-z0-9_-]{30,}"
    rb"|(?i:[A-Z]:[\\/]+(?:Users[\\/]+[^\\/\s]+[\\/]|CodexData[\\/]))"
    rb"|192\.168\.\d{1,3}\.\d{1,3}:\d{4,5}\b"
)


def git(*args):
    return subprocess.check_output(["git", *args])


def matches(path, pattern):
    path, pattern = path.casefold(), pattern.casefold()
    if pattern.startswith("/"):
        pattern = pattern[1:]
        return (path.startswith(pattern) if pattern.endswith("/")
                else fnmatch.fnmatchcase(path, pattern))
    if pattern.endswith("/"):
        return pattern[:-1] in PurePosixPath(path).parts[:-1]
    return fnmatch.fnmatchcase(PurePosixPath(path).name, pattern)


def find_private_paths(paths, ignore_text):
    if MARKER not in ignore_text:
        raise ValueError("Local-only file rules are missing from .gitignore")
    patterns = list(ALWAYS_PRIVATE)
    for line in ignore_text.split(MARKER, 1)[1].splitlines():
        line = line.strip()
        if line and not line.startswith("#"):
            patterns.append(line)

    def private(path):
        for rule in patterns:
            if rule == ".env.*" and PurePosixPath(path).name == ".env.example":
                continue
            if matches(path, rule):
                return True
        return False

    return sorted({p for p in paths if private(p)})


def sensitive_blobs(objects):
    """Read immutable blobs, including the index version of partly staged files."""
    if not objects:
        return set()

    def batch(option, ids):
        return subprocess.check_output(["git", "cat-file", option],
                                       input=b"".join(oid + b"\n" for oid in ids))

    selected = []
    for line in batch("--batch-check", objects).splitlines():
        oid, kind, size = line.split()
        if kind == b"blob" and int(size) <= 8 * 1024 * 1024:
            selected.append(oid)
    blocked = set()
    raw = batch("--batch", selected)
    offset = 0
    for expected in selected:
        end = raw.index(b"\n", offset)
        oid, kind, size = raw[offset:end].split()
        if oid != expected or kind != b"blob":
            raise ValueError("Unexpected Git object")
        offset = end + 1 + int(size) + 1
        if SENSITIVE.search(raw, end + 1, offset - 1):
            blocked.update(objects[oid])
    return blocked


def inspect_tree(revision=None):
    if revision:
        tree = git("rev-parse", "--verify", "--end-of-options",
                   revision + "^{tree}").decode().strip()
        entries = git("ls-tree", "-r", "-z", tree)
        ignore = git("show", tree + ":.gitignore")
    else:
        entries = git("ls-files", "--stage", "-z")
        ignore = git("show", ":.gitignore")
    objects = {}
    names = []
    for item in entries.split(b"\0"):
        if not item:
            continue
        metadata, path = item.split(b"\t", 1)
        mode, second, third = metadata.split()
        name = path.decode("utf-8", errors="surrogateescape")
        names.append(name)
        if mode != b"160000":  # A submodule commit may not be present locally.
            objects.setdefault(third if revision else second, []).append(name)
    return sorted(set(find_private_paths(names, ignore.decode("utf-8"))) | sensitive_blobs(objects))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--revision", help="Check a commit; default: staged files")
    args = parser.parse_args()
    try:
        blocked = inspect_tree(args.revision)
    except (subprocess.CalledProcessError, ValueError, UnicodeError) as error:
        print(f"Cannot verify public files: {error}", file=sys.stderr)
        return 2
    if blocked:
        print("Review private paths or sensitive content before publishing:", file=sys.stderr)
        for path in blocked:
            print(f"  {path!r}", file=sys.stderr)
        return 1
    print("Public tree check passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
