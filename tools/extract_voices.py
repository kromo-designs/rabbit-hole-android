#!/usr/bin/env python3
"""Pick short voice reactions (gasps, "huh?", "mm", yes/no...) from the opening scenes for the loading-screen
tap minigame, and write them as plain .ogg (BGI voice entries are a 64-byte 'bw  ' header + Ogg Vorbis).

Clips come from the first scene scripts in order, 0.45-1.4s long, at most PER_CHAR per character.
Usage: extract_voices.py <game dir> <out dir> [count] [extra Yuki clips]
Extra Yuki clips (the main character) are taken from the same opening scenes after the first pass,
0.5-1.6s, skipping clips already in <out dir>.
"""
import glob
import os
import re
import struct
import sys

MIN_S, MAX_S, PER_CHAR = 0.45, 1.4, 4


def main():
    game, out = sys.argv[1], sys.argv[2]
    count = int(sys.argv[3]) if len(sys.argv) > 3 else 16
    extra_yuki = int(sys.argv[4]) if len(sys.argv) > 4 else 0
    idx = {}
    for arc in glob.glob(os.path.join(game, "data040*.arc")):
        with open(arc, "rb") as f:
            n = struct.unpack_from("<I", f.read(16), 12)[0]
            table = f.read(n * 128)
        for i in range(n):
            e = table[i * 128:(i + 1) * 128]
            off, size = struct.unpack_from("<II", e, 96)
            idx[e[:96].split(b"\0")[0].decode()] = (arc, 16 + n * 128 + off, size)
    picked, per = [], {}
    for sc in sorted(glob.glob(os.path.join(game, "Script/CVTD/1-1_07*")))[:6]:
        data = open(sc, "rb").read()
        for m in re.finditer(rb"(?<=\x00)([a-z]{3,5})_\d{6}(?=\x00)", data):
            name, who = m.group().decode(), m.group(1).decode()
            if name not in idx or per.get(who, 0) >= PER_CHAR or name in picked:
                continue
            arc, off, size = idx[name]
            with open(arc, "rb") as f:
                f.seek(off)
                blob = f.read(size)
            secs = struct.unpack_from("<I", blob, 12)[0] / 44100
            if MIN_S <= secs <= MAX_S and blob[64:68] == b"OggS":
                picked.append(name)
                per[who] = per.get(who, 0) + 1
                open(os.path.join(out, name + ".ogg"), "wb").write(blob[64:])
                print(f"{name}  {secs:.2f}s  {size - 64} bytes")
            if len(picked) >= count:
                break
        if len(picked) >= count:
            break
    have = {f[:-4] for f in os.listdir(out) if f.endswith(".ogg")} | set(picked)
    added = 0
    for sc in sorted(glob.glob(os.path.join(game, "Script/CVTD/1-1_07*")))[:8]:
        data = open(sc, "rb").read()
        for m in re.finditer(rb"(?<=\x00)yuki_\d{6}(?=\x00)", data):
            name = m.group().decode()
            if added >= extra_yuki or name in have or name not in idx:
                continue
            arc, off, size = idx[name]
            with open(arc, "rb") as f:
                f.seek(off)
                blob = f.read(size)
            secs = struct.unpack_from("<I", blob, 12)[0] / 44100
            if 0.5 <= secs <= 1.6 and blob[64:68] == b"OggS":
                open(os.path.join(out, name + ".ogg"), "wb").write(blob[64:])
                have.add(name)
                added += 1
                print(f"{name}  {secs:.2f}s  {size - 64} bytes  (extra Yuki)")


if __name__ == "__main__":
    main()
