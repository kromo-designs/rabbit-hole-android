#!/usr/bin/env python3
"""CONFIG voice icons (SGCnfgWnd0200xx, English patch, Graphic/CVTD): tint each character's English name label
(white with a dark outline, bottom right of the portrait) in the same colour as their dialogue name
(patch_bgi.NAME_COLOURS). Strips are 3 panels of 100x132: locked "???", normal, dimmed; the last two are tinted.
Usage: recolor_cnfg_names.py <Graphic/CVTD> <out dir>"""
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402
from patch_bgi import NAME_COLOURS  # noqa: E402

ORDER = ["Yuki", "Zakuro", "Kagami", "Tsukasa", "Ayana", "Kimika", "Hasaki", "Takuji", "Tomosane"]


def main():
    src, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    for i, name in enumerate(ORDER):
        fn = f"SGCnfgWnd02{i:02d}00"
        w, h, bpp, px = cbg.read(os.path.join(src, fn))
        im = Image.frombytes("RGBA", (w, h), px, "raw", "BGRA")
        p = im.load()
        col = NAME_COLOURS[name]
        cr, cg, cb = (col >> 16) & 255, (col >> 8) & 255, col & 255
        lum = lambda c: (c[0] * 299 + c[1] * 587 + c[2] * 114) // 1000
        changes = []
        for panel in (1, 2):
            for y in range(104, h - 2):
                for x in range(panel * 100 + 40, panel * 100 + 99):
                    r, g, b, a = p[x, y]
                    if min(r, g, b) < 150 or max(r, g, b) - min(r, g, b) > 45:
                        continue
                    near_dark = any(lum(p[x + dx, y + dy]) < 70
                                    for dx in (-2, -1, 0, 1, 2) for dy in (-2, -1, 0, 1, 2)
                                    if 0 <= x + dx < w and 0 <= y + dy < h)
                    if near_dark:
                        l = lum((r, g, b)) / 255
                        changes.append((x, y, (round(cr * l), round(cg * l), round(cb * l), a)))
        for x, y, c in changes:
            p[x, y] = c
        r, g, b, a = im.split()
        cbg.write_plain(os.path.join(out, fn), w, h, Image.merge("RGBA", (b, g, r, a)).tobytes())
        print(f"{fn} {name}: {len(changes)} px tinted #{col:06x}")


if __name__ == "__main__":
    main()
