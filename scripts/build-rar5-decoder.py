"""Build the opt-in BYBUS arm64 RAR5 decoder from a verified upstream release."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import tarfile
import tempfile

RELEASE = "3.8.11"
SOURCE_SHA256 = "a3dc0872b1b39da34dc18ef1b944f0f11ffd37425d70ae04be679279f1cf43d2"
TAG_COMMIT = "03036ffa409a2aa1c5bbad35be2202641a040fda"
NDK_VERSION = "30.0.14904198"
NDK_REVISION = NDK_VERSION + "-beta1"
ANDROID_API = 26
ROOT = Path(__file__).resolve().parents[1]
JNI_EXPORT = "Java_com_example_limbuszhcn_mods_AndroidRar5Decoder_nativeDecodeRar5"
WRAPPER_SOURCES = ("rar5_decoder.c", "rar5_decoder.h", "rar5_jni.c")
DISABLED = (
    "MBEDTLS NETTLE OPENSSL MD LIBB2 LZ4 LZO LZMA ZSTD ZLIB BZip2 LIBXML2 BSDXML EXPAT "
    "WIN32_XMLLITE PCREPOSIX PCRE2POSIX LIBGCC CNG TAR CPIO CAT UNZIP XATTR ACL ICONV TEST INSTALL WERROR"
).split()


def run(arguments, **kwargs):
    return subprocess.run([str(x) for x in arguments], check=True, **kwargs)


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_elf(readelf, library):
    elf = run([readelf, "-h", "-l", "-d", "--dyn-syms", "--wide", library], capture_output=True, text=True).stdout
    if not re.search(r"Machine:\s+AArch64\b", elf):
        raise ValueError("decoder is not Android ARM64")
    load_rows = [row.split() for row in elf.splitlines() if row.lstrip().startswith("LOAD ")]
    if not load_rows or any(
        int(row[-1], 16) < 16384 or (int(row[1], 16) - int(row[2], 16)) % 16384 for row in load_rows
    ):
        raise ValueError("decoder ELF has a LOAD segment that is not 16 KiB compatible")
    needed = re.findall(r"\(NEEDED\)\s+Shared library: \[(.*?)\]", elf)
    if not needed or set(needed) - {"libc.so", "libdl.so"}:
        raise ValueError(f"unexpected RAR5 decoder dependencies: {needed}")
    exports = set(re.findall(r"FUNC\s+(?:GLOBAL|WEAK)\s+DEFAULT\s+[0-9]+\s+(\S+)", elf))
    if exports != {JNI_EXPORT}:
        raise ValueError(f"unexpected native exports: {exports}")
    return elf


def licences(upstream, linker_map):
    src = upstream / "libarchive"
    linked_sources = sorted(set(re.findall(r"libarchive\.a\(([^()]+?\.c)\.o\)", linker_map.read_text(encoding="utf-8"))))
    if "archive_read_support_format_rar5.c" not in linked_sources or any(
        name.startswith(("archive_write", "archive_read_extract")) or
        (name.startswith("archive_read_support_format_") and name != "archive_read_support_format_rar5.c")
        for name in linked_sources
    ):
        raise ValueError("the final module did not retain only the requested reader")
    parts = [f"libarchive {RELEASE} / upstream {TAG_COMMIT}", (upstream / "COPYING").read_text(encoding="utf-8")]
    for path in [src / name for name in linked_sources] + sorted(src.glob("*.h")):
        text = path.read_text(encoding="utf-8", errors="replace")
        header = re.match(r"\ufeff?\s*(/\*.*?\*/)", text, flags=re.DOTALL)
        if header:
            parts.extend([path.name, header.group(1)])
    return "\n\n".join(parts) + "\n", linked_sources


def unpack_upstream(compressed, stage):
    prefix = f"libarchive-{RELEASE}"
    with tarfile.open(compressed, mode="r:xz") as source:
        files = source.getmembers()
        if len(files) > 10_000 or sum(member.size for member in files) > 200 * 1024 * 1024:
            raise ValueError("unexpected upstream source tree size")
        for member in files:
            parts = Path(member.name).parts
            if not parts or parts[0] != prefix or ".." in parts or not (member.isfile() or member.isdir()):
                raise ValueError("unexpected member in the pinned upstream source")
        source.extractall(stage, members=files, filter="data")
    return stage / prefix


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--archive", type=Path, required=True, help="upstream's libarchive-3.8.11.tar.xz")
    p.add_argument("--sdk", type=Path, required=True, help="existing Android SDK containing the project-pinned NDK")
    p.add_argument("--cmake", default=shutil.which("cmake"))
    p.add_argument("--ninja", default=shutil.which("ninja"))
    p.add_argument("--scratch", type=Path, required=True)
    args = p.parse_args()
    if not args.cmake or not args.ninja:
        p.error("an existing CMake and Ninja are required")
    if sha256(args.archive) != SOURCE_SHA256:
        p.error("libarchive release SHA-256 mismatch")
    host = {"Windows": "windows-x86_64", "Linux": "linux-x86_64"}.get(platform.system())
    if host is None:
        p.error("this script has no verified NDK host profile for this operating system")
    ndk = args.sdk.resolve(strict=True) / "ndk" / NDK_VERSION
    revision = (ndk / "source.properties").read_text(encoding="utf-8")
    if not re.search(rf"^Pkg\.Revision\s*=\s*{re.escape(NDK_REVISION)}\s*$", revision, re.MULTILINE):
        p.error("NDK source.properties does not match BYBUS' pinned revision")
    bin_dir = ndk / "toolchains" / "llvm" / "prebuilt" / host / "bin"
    extension = ".exe" if host.startswith("windows") else ""
    clang = bin_dir / f"clang{extension}"
    readelf = bin_dir / f"llvm-readelf{extension}"
    strip = bin_dir / f"llvm-strip{extension}"
    scratch = args.scratch.resolve()
    scratch.mkdir(parents=True, exist_ok=True)
    output = ROOT / "app" / "build" / "generated" / "rar5"
    lib_output = output / "jniLibs" / "arm64-v8a" / "libbybus_rar5.so"
    licence_output = output / "assets" / "licenses" / "libarchive-rar5.txt"
    with tempfile.TemporaryDirectory(dir=scratch, prefix="bybus-rar5-") as tmp:
        stage = Path(tmp).resolve(strict=True)
        if stage.parent != scratch.resolve(strict=True):
            raise ValueError("temporary source root is outside the selected scratch directory")
        # Build only the immutable-size, verified copy under this private staging root.
        source_copy = stage / "upstream-release.tar.xz"
        shutil.copyfile(args.archive, source_copy)
        if sha256(source_copy) != SOURCE_SHA256:
            raise ValueError("official release archive changed before the private build")
        upstream = unpack_upstream(source_copy, stage)
        build = stage / "build"
        flags = [f"-DENABLE_{name}=OFF" for name in DISABLED]
        run([args.cmake, "-S", upstream, "-B", build, "-G", "Ninja", f"-DCMAKE_MAKE_PROGRAM={args.ninja}",
             f"-DCMAKE_TOOLCHAIN_FILE={ndk / 'build/cmake/android.toolchain.cmake'}",
             "-DANDROID_ABI=arm64-v8a", f"-DANDROID_PLATFORM=android-{ANDROID_API}", "-DANDROID_STL=none",
             "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON", "-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=OFF",
             "-DCMAKE_POSITION_INDEPENDENT_CODE=ON", "-DDONT_FAIL_ON_CRC_ERROR=OFF", "-DPOSIX_REGEX_LIB=LIBC",
             "-DCMAKE_C_FLAGS=-ffunction-sections -fdata-sections -fvisibility=hidden "
             f"\"-ffile-prefix-map={stage.as_posix()}=bybus-rar5-build\"", *flags])
        run([args.cmake, "--build", build, "--target", "archive_static", "--parallel", "2"])
        lib = stage / lib_output.name
        linker_map = stage / "linked.txt"
        native_src = ROOT / "app/src/main/cpp/rar5"
        run([clang, f"--target=aarch64-linux-android{ANDROID_API}", "-shared", "-fPIC", "-O2", "-Wall", "-Wextra",
             "-Werror", "-fstack-protector-strong", "-D_FORTIFY_SOURCE=2", "-fvisibility=hidden",
             "-ffunction-sections", "-fdata-sections", f"-ffile-prefix-map={ROOT.as_posix()}=bybus-worktree",
             "-Wl,--no-undefined,--gc-sections,--exclude-libs,ALL,-z,max-page-size=16384,-z,common-page-size=16384",
             f"-Wl,-Map,{linker_map}", f"-I{upstream / 'libarchive'}", native_src / "rar5_decoder.c",
             native_src / "rar5_jni.c", build / "libarchive" / "libarchive.a", "-o", lib])
        # Finalize the ELF before sealing, independent of AGP's symbol-stripping policy.
        run([strip, "--strip-debug", lib])
        elf = verify_elf(readelf, lib)
        licence_text, linked_sources = licences(upstream, linker_map)
        lib_output.parent.mkdir(parents=True, exist_ok=True)
        licence_output.parent.mkdir(parents=True, exist_ok=True)
        licence_output.write_text(licence_text, encoding="utf-8")
        (output / "decoder-elf.txt").write_text(elf, encoding="utf-8")
        (output / "decoder.json").write_text(json.dumps({
            "release": RELEASE, "sourceSha256": SOURCE_SHA256, "commit": TAG_COMMIT, "ndk": NDK_REVISION,
            "api": ANDROID_API, "abi": "arm64-v8a", "pageSize": 16384, "librarySha256": sha256(lib),
            "noticeSha256": sha256(licence_output),
            "wrapperSources": {name: sha256(native_src / name) for name in WRAPPER_SOURCES},
            "compiler": run([clang, "--version"], capture_output=True, text=True).stdout.splitlines()[0],
            "libarchiveObjects": linked_sources,
        }, indent=2) + "\n", encoding="utf-8")
        ready = lib_output.with_suffix(".tmp")
        shutil.copyfile(lib, ready)
        os.replace(ready, lib_output)
        print(f"Built {lib_output} from verified libarchive {RELEASE}")


if __name__ == "__main__":
    main()
