"""Check whether an already-built APK contains exactly the sealed opt-in RAR5 module."""
import argparse
from hashlib import file_digest
import json
from pathlib import Path
import struct
from zipfile import ZIP_STORED, ZipFile

NATIVE = "lib/arm64-v8a/libbybus_rar5.so"
NOTICE = "assets/licenses/libarchive-rar5.txt"


def verify_package(apk_path, enabled, seal=None):
    with apk_path.open("rb") as raw, ZipFile(raw) as apk:
        libraries = [entry for entry in apk.infolist() if entry.filename.rsplit("/", 1)[-1] == "libbybus_rar5.so"]
        notices = [entry for entry in apk.infolist() if entry.filename == NOTICE]
        if not enabled:
            if libraries or notices:
                raise ValueError("an OFF APK contains an opt-in RAR5 artifact")
            return {"enabled": False, "libraryEntries": 0, "noticeEntries": 0}
        if seal is None or seal.get("abi") != "arm64-v8a" or seal.get("pageSize") != 16384:
            raise ValueError("an ON APK needs a verified arm64 / 16 KiB build receipt")
        if len(libraries) != 1 or libraries[0].filename != NATIVE or len(notices) != 1:
            raise ValueError("ON APK must have exactly the arm64 decoder and its notice")
        binary = libraries[0]
        if not (0 < binary.file_size <= 16 * 1024 * 1024 and
                0 < notices[0].file_size <= 1024 * 1024):
            raise ValueError("packaged decoder or notice exceeds the expected inspection budget")
        raw.seek(binary.header_offset)
        header = struct.unpack("<4s5H3I2H", raw.read(30))
        data_offset = binary.header_offset + 30 + header[-2] + header[-1]
        if header[0] != b"PK\x03\x04" or binary.compress_type != ZIP_STORED or header[3] != ZIP_STORED:
            raise ValueError("the APK decoder must be stored rather than recompressed")
        if data_offset % 16384:
            raise ValueError("the APK decoder data is not ZIP-aligned to 16 KiB")
        with apk.open(binary) as stream:
            binary_digest = file_digest(stream, "sha256").hexdigest()
        with apk.open(notices[0]) as stream:
            notice_digest = file_digest(stream, "sha256").hexdigest()
        if binary_digest != seal.get("librarySha256") or notice_digest != seal.get("noticeSha256"):
            raise ValueError("packaged decoder or notice does not match its source-build receipt")
        return {"enabled": True, "librarySha256": binary_digest, "noticeSha256": notice_digest,
                "zipDataOffset": data_offset}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk", type=Path)
    p.add_argument("--expect", choices=("off", "on"), required=True)
    p.add_argument("--seal", type=Path, help="decoder.json from the opt-in source build")
    args = p.parse_args()
    seal = json.loads(args.seal.read_text(encoding="utf-8")) if args.seal else None
    print(json.dumps(verify_package(args.apk, args.expect == "on", seal), indent=2))


if __name__ == "__main__":
    main()
