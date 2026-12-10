#!/usr/bin/env python3
"""Build the patch list the app applies to the game folder (assets/subahibi/gamepatch.txt).

Compares original game files with their patched versions and records every changed byte run:

    F <relative path> <original size>
    P <offset> <length> <crc32 of original bytes> <crc32 of patched bytes> <original XOR patched, hex>
    ...

No game bytes are stored: a run holds only checksums and the XOR difference, useless without the game.
The app applies a file's runs only when every run's original bytes match (or skips the file when all
runs already show the patched bytes), so it never touches files it does not recognise.

Usage: make_patch_list.py <original game dir> <out.txt> <relpath>=<patched file> ...
       a <relpath>=<dir> entry pairs every file in <dir> with <relpath>/<name>.
"""
import os
import sys
import zlib


def runs(a, b):
    i, n = 0, len(a)
    while i < n:
        if a[i] != b[i]:
            j = i
            while j < n and a[j] != b[j]:
                j += 1
            yield i, a[i:j], b[i:j]
            i = j
        else:
            i += 1


def main():
    orig_dir, out = sys.argv[1], sys.argv[2]
    pairs = []
    for spec in sys.argv[3:]:
        rel, path = spec.split("=", 1)
        if os.path.isdir(path):
            for name in sorted(os.listdir(path)):
                pairs.append((f"{rel}/{name}", os.path.join(path, name)))
        else:
            pairs.append((rel, path))
    lines, files, total = [], 0, 0
    for rel, patched in pairs:
        a = open(os.path.join(orig_dir, rel), "rb").read()
        b = open(patched, "rb").read()
        if len(a) != len(b):
            sys.exit(f"{rel}: size differs ({len(a)} vs {len(b)})")
        rs = list(runs(a, b))
        if not rs:
            continue
        lines.append(f"F {rel} {len(a)}")
        for off, o, p in rs:
            lines.append(f"P {off} {len(o)} {zlib.crc32(o):08x} {zlib.crc32(p):08x} {bytes(x ^ y for x, y in zip(o, p)).hex()}")
        files += 1
        total += len(rs)
    open(out, "w").write("\n".join(lines) + "\n")
    print(f"{out}: {files} files, {total} byte runs, {os.path.getsize(out)} bytes")


if __name__ == "__main__":
    main()
