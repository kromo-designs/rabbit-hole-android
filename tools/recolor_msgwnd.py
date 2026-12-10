#!/usr/bin/env python3
"""Dark UI for the dialogue box. (1) Box images: dark: keep each pixel's alpha (the see-through gradient) and the faint
diagonal stripes, replace the light blue-grey with charcoal. Writes the engine's plain image format.

(2) The eight bottom buttons (SAVE, LOAD, Q.SAVE, Q.LOAD, AUTO, SKIP, CONFIG, Hide W.; 3-state strips in
sysgrp.arc, SGMsgWnd000000-000700): colours inverted (white icons/labels on dark pills), alpha kept.

Usage: recolor_msgwnd.py <Graphic/CVTD dir> <out dir> [base] [stripe]   (sysgrp.arc read from <Graphic>/../../)
"""
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

# Darkened panels: full-screen 14-line text panel, backlog panel and its bottom tray.
# (The normal 4-line dialogue box SGMsgWnd990000 is drawn from scratch by make_msgbox.py.)
FILES = ["SGMsgWnd990100", "SGLogWnd990000"]
ARC_DARK = ["SGLogWnd990100"]
# Inverted 3-state button strips: 8 bottom buttons, backlog arrows/BACK and scrollbar parts.
# Title screen menu buttons (START, LOAD, ...; 3-state strips). The English patch's versions live in
# Graphic/CVTD; the two it doesn't override come from sysgrp.arc.
PATCH_INVERT = [f"SGTitle{a}{b}00" for a in ("00", "10") for b in ("00", "01", "02", "03", "04", "10", "11", "12", "14")]
ARC_INVERT_EXTRA = ["SGTitle000500", "SGTitle100500"]
ARC_INVERT = [f"SGMsgWnd000{i}00" for i in range(8)] + ARC_INVERT_EXTRA + \
             ["SGLogWnd000000", "SGLogWnd000100", "SGLogWnd000200", "SGLogWnd100000", "SGLogWnd100100", "SGLogWnd100200"]

# Save/Load screen: the slot bar ("DATE:") and the confirmation pop-ups (Load this save file? ...): light
# translucent panels with dark text -> grey-inverted (black panel, white text, no tint), a little more opaque.
PATCH_GREYINV = ["SGDialog990000", "SGDialog990100", "SGDialog990300", "SGDialog990400", "SGDialog990500", "SGDialog990700"]
ARC_GREYINV = ["SGUsDtWnd900100"]
# Yes / No buttons of those pop-ups (3-state strips), inverted like the title buttons.
PATCH_INVERT += ["SGDialog000000", "SGDialog000100"]
GREYINV_ALPHA = 1.25


def main():
    src, dst = sys.argv[1], sys.argv[2]
    base = int(sys.argv[3]) if len(sys.argv) > 3 else 18
    stripe = float(sys.argv[4]) if len(sys.argv) > 4 else 0.5
    os.makedirs(dst, exist_ok=True)
    arc = os.path.join(src, "..", "..", "sysgrp.arc")
    jobs = [(name, cbg.read(os.path.join(src, name))) for name in FILES] + \
           [(name, cbg.decode_any(cbg.arc_entry(arc, name))) for name in ARC_DARK]
    for name, (w, h, bpp, px) in jobs:
        out = bytearray(px)
        for i in range(0, len(out), 4):
            if out[i + 3] == 0:
                continue
            lum = (px[i] + px[i + 1] + px[i + 2]) // 3
            v = min(255, int(base + (255 - lum) * stripe))
            out[i], out[i + 1], out[i + 2] = v, v, v                          # neutral charcoal
        cbg.write_plain(os.path.join(dst, name), w, h, out)
        print(f"{name}: {w}x{h} -> {os.path.join(dst, name)}")

    grey_jobs = [(name, cbg.read(os.path.join(src, name))) for name in PATCH_GREYINV] + \
                [(name, cbg.decode_any(cbg.arc_entry(arc, name))) for name in ARC_GREYINV]
    for name, (w, h, bpp, px) in grey_jobs:
        out = bytearray(px)
        for j in range(0, len(out), 4):
            lum = (px[j] * 114 + px[j + 1] * 587 + px[j + 2] * 299) // 1000
            v = 255 - lum
            out[j], out[j + 1], out[j + 2] = v, v, v
            out[j + 3] = min(255, int(px[j + 3] * GREYINV_ALPHA))
        cbg.write_plain(os.path.join(dst, name), w, h, out)
        print(f"{name}: {w}x{h} grey-inverted -> {os.path.join(dst, name)}")

    inv_jobs = [(name, cbg.read(os.path.join(src, name))) for name in PATCH_INVERT] + \
               [(name, cbg.decode_any(cbg.arc_entry(arc, name))) for name in ARC_INVERT]
    for name, (w, h, bpp, px) in inv_jobs:
        out = bytearray(px)
        for j in range(0, len(out), 4):
            out[j], out[j + 1], out[j + 2] = 255 - px[j], 255 - px[j + 1], 255 - px[j + 2]
        cbg.write_plain(os.path.join(dst, name), w, h, out)
        print(f"{name}: {w}x{h} inverted -> {os.path.join(dst, name)}")


if __name__ == "__main__":
    main()
