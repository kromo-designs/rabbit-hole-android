#!/usr/bin/env python3
""""Unlock everything" variant of the gallery / scene-replay checks (launcher toggle).

scrsys._bp (sysprg.arc) registers the scenario opcodes that setupforgallery / setupforreplay use:
  0x13c (handler at code 0x1270): for each CG name of a gallery thumbnail, out[i] = flag lookup (sys 80.85);
        the store at 0x132d loads that answer ("04 24 03 08 02") -> "02 01 00 00 00" (push 1) = every CG seen.
  0x13a (handler at code 0x10c2): registers a replay scene; its first argument (local 0xc) is the scene's
        "seen" flag, read once at 0x117f ("04 0c 00 08 02") -> push 1 = every scene playable.
Only the menus' checks change: sys 80.85 itself is left alone, so the game keeps recording real progress
in BGI.gdb, and turning the toggle off shows exactly what was earned. The music room has no lock.

Writes <out>/plain/Script/CVTD/scrsys._bp (unchanged, decompressed: what ships by default) and
<out>/unlock/Script/CVTD/scrsys._bp (patched).
Usage: patch_unlock.py <game dir> <assets/subahibi>"""
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

PATCHES = [  # (code offset, original, replacement)
    (0x132d, bytes.fromhex("0424030802"), bytes.fromhex("0201000000")),   # gallery: CG seen
    (0x117f, bytes.fromhex("040c000802"), bytes.fromhex("0201000000")),   # replay: scene seen
]


def main():
    game, assets = sys.argv[1], sys.argv[2]
    raw = cbg.arc_entry(os.path.join(game, "sysprg.arc"), "scrsys._bp")
    plain = bytes(cbg.dsc_decode(raw) if raw.startswith(b"DSC FORMAT 1.00") else raw)
    code = int.from_bytes(plain[0:4], "little")
    patched = bytearray(plain)
    for off, old, new in PATCHES:
        at = code + off
        if patched[at:at + len(old)] != old:
            sys.exit(f"unexpected bytes at code {off:#x}: {patched[at:at + len(old)].hex()}")
        patched[at:at + len(old)] = new
    for sub, data in (("gamefiles", plain), ("unlock", bytes(patched))):
        path = os.path.join(assets, sub, "Script", "CVTD", "scrsys._bp")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, "wb").write(data)
        print(path, len(data))


if __name__ == "__main__":
    main()
