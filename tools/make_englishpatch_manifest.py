#!/usr/bin/env python3
"""Fingerprints of the Oneline English patch for the Full Voice HD edition.

Writes one line per patch file:  <path relative to the game folder> <size> <md5>
The app uses it to find the patch inside the player's downloaded archives and to check every file it
extracts. Only sizes and checksums are written, no game or translation bytes.

    python3 make_englishpatch_manifest.py <game folder with the patch installed> <out.txt>
"""
import hashlib, os, sys

game, out = sys.argv[1], sys.argv[2]
rows = []
for top in ("Script/CVTD", "Graphic/CVTD"):
    for name in sorted(os.listdir(os.path.join(game, top))):
        if name.endswith(".orig") or name.startswith("."):
            continue
        rows.append(f"{top}/{name}")
rows.append("ipl._bp")
with open(out, "w") as f:
    f.write("# Oneline English patch (Full Voice HD r56597): path size md5. Built by tools/make_englishpatch_manifest.py\n")
    for rel in rows:
        data = open(os.path.join(game, rel), "rb").read()
        f.write(f"{rel} {len(data)} {hashlib.md5(data).hexdigest()}\n")
print(len(rows), "files")
