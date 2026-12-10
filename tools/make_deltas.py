#!/usr/bin/env python3
"""Turn the patched game files (patched/{gamefiles,intro,unlock,fullcredits}; fullcredits = the
ending scripts with the original staff-roll timing, used when the launcher's short-credits switch is off) into public, game-free deltas.

For every patched file the source is the player's own copy: the English patch's loose file when the game
folder has one, else the entry of the same name in the game's .arc archives. The app decodes that source
exactly as this script does (DSC -> bytes, CompressedBG v1/v2 -> plain 32-bit bitmap) and XORs it with
the delta, so the delta is meaningless without the game. Writes:
    <assets>/delta/<variant>/<rel>.z     zlib(patched XOR decoded source)
    <assets>/delta.txt                   "<variant> <rel> <source: loose|arc name> <size> <md5 of result>"
Voice clips for the loading screen are listed by archive entry name in <assets>/voices.txt.

Usage: make_deltas.py <game dir> <patched dir> <assets/subahibi>"""
import glob
import hashlib
import os
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402


def decode(data):
    if data.startswith(b"DSC FORMAT 1.00"):
        data = bytes(cbg.dsc_decode(data))
    if data.startswith(b"CompressedBG___"):
        w, h, bpp, px = cbg.decode(data)
        if bpp != 32:
            raise ValueError("only 32-bit CompressedBG is handled")
        return struct.pack("<HHH", w, h, 32) + b"\0" * 10 + bytes(px)
    return data


def main():
    game, patched, assets = sys.argv[1:4]
    index = {}
    for arc in sorted(glob.glob(os.path.join(game, "*.arc"))):
        with open(arc, "rb") as f:
            head = f.read(16)
            if not head.startswith(b"BURIKO ARC20"):
                continue
            n = struct.unpack_from("<I", head, 12)[0]
            table = f.read(n * 128)
        for i in range(n):
            index[table[i * 128:i * 128 + 96].split(b"\0")[0].decode("cp932")] = os.path.basename(arc)
    lines, total = [], 0
    for variant in ("gamefiles", "intro", "unlock", "fullcredits"):
        root = os.path.join(patched, variant)
        for dirpath, _, files in os.walk(root):
            for name in sorted(files):
                if name.startswith("."):
                    continue
                rel = os.path.relpath(os.path.join(dirpath, name), root)
                want = open(os.path.join(dirpath, name), "rb").read()
                loose = os.path.join(game, rel)
                if os.path.isfile(loose):
                    source, raw = "loose", open(loose, "rb").read()
                else:
                    source = index[name]
                    raw = cbg.arc_entry(os.path.join(game, source), name)
                orig = decode(raw)
                if len(orig) != len(want):
                    sys.exit(f"{variant}/{rel}: size {len(orig)} != {len(want)}")
                delta = zlib.compress(bytes(a ^ b for a, b in zip(want, orig)), 9)
                out = os.path.join(assets, "delta", variant, rel + ".z")
                os.makedirs(os.path.dirname(out), exist_ok=True)
                open(out, "wb").write(delta)
                total += len(delta)
                lines.append(f"{variant} {rel} {source} {len(want)} {hashlib.md5(want).hexdigest()}")
    open(os.path.join(assets, "delta.txt"), "w").write("\n".join(lines) + "\n")
    voices = sorted(os.path.splitext(v)[0] for v in os.listdir(os.path.join(patched, "voices")) if v.endswith(".ogg"))
    open(os.path.join(assets, "voices.txt"), "w").write("\n".join(voices) + "\n")
    print(f"{len(lines)} deltas, {total} bytes; {len(voices)} voices")


if __name__ == "__main__":
    main()
