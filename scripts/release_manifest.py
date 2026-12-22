"""Check the compiled manifest before creating any public APK or update metadata."""
import re


def verify_release_manifest(tree: str) -> None:
    # The Android Gradle plugin can inject testOnly even in a signed release.
    # ADB's -t option would hide this failure from an installation smoke test.
    if len(re.findall(r'^[ \t]*E: application\b', tree, re.MULTILINE)) != 1:
        raise ValueError('Expected one application in aapt dump xmltree')
    for line in tree.splitlines():
        attr = re.match(r'\s*A: android:(testOnly|debuggable)\b', line)
        if not attr:
            continue
        # Only an absent flag or a literal false is safe for distribution.
        value = line.partition('=')[2].strip()
        if not re.fullmatch(r'(?:\(type 0x12\)0x0+|false)', value, re.IGNORECASE):
            raise ValueError(f'Unsafe release flag android:{attr[1]}. Rebuild with plain :app:assembleRelease')
