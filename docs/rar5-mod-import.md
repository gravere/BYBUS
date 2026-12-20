# Direct RAR5 Mod ingestion (opt-in source build)

The normal Mod import recognizes an unchanged RAR5 file by its eight-byte signature. Android receives the original bytes through the same document-picker path used by ZIP/7z. The decoder only stages verified regular files for the existing Mod compatibility checks. It cannot run an installer or make a desktop asset or plugin compatible with Android. Existing ZIP and 7z behavior does not change.

## Pinned dependency

- [libarchive v3.8.11](https://github.com/libarchive/libarchive/releases/tag/v3.8.11), verified tag commit 03036ffa409a2aa1c5bbad35be2202641a040fda.
- Official source asset libarchive-3.8.11.tar.xz only; publisher API SHA-256 a3dc0872b1b39da34dc18ef1b944f0f11ffd37425d70ae04be679279f1cf43d2. The build script will not accept a different SHA-256. It does not download anything. The publisher detached signature was independently verified against the release-tag signer fingerprint 659C84C0E23EA1FA97E0B58CC040B508D63D2B36.
- The upstream release contains security updates. For example, the maintained RAR5 branch includes [bounded unpacked-size enforcement](https://github.com/libarchive/libarchive/pull/3187). An older libarchive AAR, command-line archiver, or archive's bundled installer is not used.
- The generated notices carry libarchive COPYING, per-source copyright notices, and upstream BLAKE2 notices. The linked source list is written to decoder.json. The module does not introduce a system dependency on OpenSSL, mbed TLS, liblzma, zstd, bzip2, or zlib.

## Build

Use Python 3.12 or newer, the existing project NDK directory 30.0.14904198 (r30-beta1), CMake and Ninja. From this worktree:

    python scripts/build-rar5-decoder.py --archive <official-release-tar.xz> --sdk <existing-android-sdk> --cmake <cmake> --ninja <ninja> --scratch <local-temp-directory>

This writes an arm64-v8a / API 26 module and notices under app/build/generated/rar5. It checks the AArch64 ELF, 16 KiB LOAD alignment, native exports, linked reader and system-library dependencies before sealing the final ELF and notices. Nothing is prebuilt or fetched by Gradle.

Ordinary builds are OFF even if old artifacts remain in that directory. To enable the module for a local candidate, use -PbybusEnableRar5=true. Gradle then requires the pinned profile, hashes of the current JNI source, and hashes of the binary and notices; rebuild the artifacts after cleaning app/build or modifying the wrapper. The packaged ELF must be identical to the sealed ELF.

Verify the actual APK as a separate step, not just the generated file:

    python scripts/rar5/verify_packaged_decoder.py <ordinary-apk> --expect off
    python scripts/rar5/verify_packaged_decoder.py <opt-in-apk> --expect on --seal app/build/generated/rar5/decoder.json

This validates the module contents and ZIP alignment of the ON APK, but does not establish Android runtime support. Normal device acceptance should also check the old Mod selection and active generation after an import error, and assess storage headroom and import cancellation for large inputs. Decoding still occurs inside the BYBUS app process.

## Safety envelope

A full [RAR5 header scan](https://www.rarlab.com/technote.htm) validates archive structure, header CRC, known output sizes, dictionary limit, one archive boundary, UTF-8 path components, case/normalization aliases, file/directory tree conflicts, and limits on records, input and expanded bytes. The first scope is plain single-volume, non-solid RAR5, with ordinary file and directory records and optional stored quick-open metadata. Reads never trust that index. Encrypted/split/solid archives, links/redirections, ACLs, alternate streams, unknown fields, and newer compression epochs fail closed before entering libarchive. Neither native nor Kotlin code applies archived ownership, permissions, or timestamps.

The native library shares the checked read-only descriptor, enables only the unfiltered RAR5 reader, and cannot open output files or arbitrary paths. Each emitted entry and actual output byte count must match the approved order and known size; checksums are checked before reporting verified staging. Writes use exclusive creates under the application's private temporary import directory, owned by ModStore. A subsequent verification failure discards that transaction and cannot update the existing Mod selection. The importer does not execute member bytes. A .bat file may be encountered as inert source data, not an installation instruction.

## Verification boundary

Rar5IndexTest uses small format-conformance, limit, unsupported-metadata and staging fixtures. One test calls the normal ModStore.import entry with a deterministic host backend to check control flow and failure rollback without requiring an Android runtime. The user's original archive is not tracked; set BYBUS_OWNED_RAR5_FIXTURE only for a locally authorized file. scripts/rar5/host_read_proof.c and verify_host_read_proof.py optionally verify the native core from the pinned source on a host against independent per-member source hashes without writing member payloads.

A complete native read does not establish that the underlying Mod's textures, animation, audio, or scripts run in-game. Neither a host test nor an aligned ELF is an Android import, rendering, or release acceptance result.
