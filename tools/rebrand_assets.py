#!/usr/bin/env python3
"""Rewrite Winlator's hardcoded install path so the APK can use its own package id.

Winlator's Linux runtime (glibc, box64, wine, mesa drivers, config files) is built with
the absolute prefix /data/data/com.winlator/... baked in. Our package id "com.subahibi" is
exactly the same length as "com.winlator", so a byte-for-byte replacement keeps every ELF
binary, offset table and tar header valid.

Usage: rebrand_assets.py <path/to/app/src/main>
Idempotent: files that no longer contain the old path are left untouched.
Needs the `zstandard` module (pip install zstandard).
"""
import io
import os
import sys
import tarfile

import zstandard

OLD_PKG = b"com.winlator"
NEW_PKG = b"com.subahibi"
assert len(OLD_PKG) == len(NEW_PKG)
PAIRS = [(b"/data/data/" + OLD_PKG, b"/data/data/" + NEW_PKG),
         (b"/data/user/0/" + OLD_PKG, b"/data/user/0/" + NEW_PKG)]


def patch_bytes(data: bytes) -> bytes:
    for old, new in PAIRS:
        data = data.replace(old, new)
    return data


def patch_str(s: str) -> str:
    return patch_bytes(s.encode("utf-8", "surrogateescape")).decode("utf-8", "surrogateescape")


def needs_patch(data: bytes) -> bool:
    return any(old in data for old, _ in PAIRS)


def patch_tzst(path: str) -> int:
    with open(path, "rb") as f:
        raw = zstandard.ZstdDecompressor().stream_reader(f).read()
    if not needs_patch(raw):
        return 0
    src = tarfile.open(fileobj=io.BytesIO(raw), mode="r:")
    out = io.BytesIO()
    dst = tarfile.open(fileobj=out, mode="w:", format=src.format)
    count = 0
    for m in src:
        data = None
        if m.isfile():
            data = src.extractfile(m).read()
            if needs_patch(data):
                data = patch_bytes(data)
                count += 1
        if m.issym() or m.islnk():
            new_link = patch_str(m.linkname)
            if new_link != m.linkname:
                m.linkname = new_link
                count += 1
        m.name = patch_str(m.name)
        dst.addfile(m, io.BytesIO(data) if data is not None else None)
    dst.close()
    cctx = zstandard.ZstdCompressor(level=19, threads=-1)
    tmp = path + ".tmp"
    with open(tmp, "wb") as f:
        f.write(cctx.compress(out.getvalue()))
    os.replace(tmp, path)
    return count


def patch_plain(path: str) -> int:
    with open(path, "rb") as f:
        data = f.read()
    if not needs_patch(data):
        return 0
    with open(path, "wb") as f:
        f.write(patch_bytes(data))
    return 1


def main(main_dir: str) -> None:
    total = 0
    for sub in ("assets", "jniLibs", "cpp"):
        for root, _, files in os.walk(os.path.join(main_dir, sub)):
            for name in files:
                p = os.path.join(root, name)
                n = patch_tzst(p) if name.endswith(".tzst") else patch_plain(p)
                if n:
                    print(f"patched {n:5d}  {os.path.relpath(p, main_dir)}")
                    total += n
    print(f"done, {total} entries patched")


if __name__ == "__main__":
    main(sys.argv[1])
