#!/usr/bin/env python3
"""Bigger, wider-spaced page numbers ("PAGE: 1 2 3 ...") on the Save/Load and CG/Scene gallery screens, for touch.

How the engine draws them: bitmap._bp cuts each page button out of two full-screen overlays (dim + bright)
with syscall 90.1f (x = base + 43*i, y = 80, 32x32); usdtwnd._bp / omakecg._bp then place those buttons on
screen. patch_pagebuttons.py moves and enlarges those boxes (BOX_W x BOX_H, pitch PITCH, same place as the
on-screen position) and this script redraws the overlays to match: every digit is cut out of the original
overlays, two-digit numbers are re-set with tighter spacing, everything is scaled up, given a stronger black
drop shadow and centred in its new box. The strip stays right-aligned where it was and grows to the left.

"PAGE:" moves left too: on Save/Load it is painted into the two background pictures (erased there and drawn
again at its new place); the galleries draw it as its own image, moved by patch_pagebuttons.py.

Usage: make_pagebuttons.py <game dir> <out dir>
"""
import os
import sys

from PIL import Image, ImageChops, ImageFilter

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

OLD_PITCH, OLD_Y = 43, 80
BOX_W, BOX_H, PITCH, BOX_Y = 46, 40, 56, 80
SCALE = 1.3
DIGIT_GAP = 0                       # px between the two digits of 10, 11, 12 (before scaling)

SAVE = dict(imgs=("SGUsDtWnd000000", "SGUsDtWnd000001"), n=12, old_start=738, new_start=588)
GALLERIES = [dict(imgs=(f"{p}200000", f"{p}200001"), n=9, old_start=824, new_start=706) for p in ("SGCG", "SGScene")]
SAVE_BGS = ["SGUsDtWnd990000", "SGUsDtWnd990100"]
SAVE_LABEL_BOX = (626, 72, 738, 118)          # where "PAGE:" is painted in the save/load backgrounds
SAVE_LABEL_RIGHT = 578                         # new right edge of "PAGE:" (first box starts at 588)


def load(game, name):
    p = os.path.join(game, "Graphic", "CVTD", name)
    data = open(p, "rb").read() if os.path.exists(p) else cbg.arc_entry(os.path.join(game, "sysgrp.arc"), name)
    w, h, bpp, px = cbg.decode_any(data)
    img = Image.frombytes("RGBA" if bpp == 32 else "RGB", (w, h), px, "raw", "BGRA" if bpp == 32 else "BGR")
    return img.convert("RGBA")


def save(img, out, name):
    r, g, b, a = img.split()
    cbg.write_plain(os.path.join(out, name), img.width, img.height, Image.merge("RGBA", (b, g, r, a)).tobytes())


def tighten(glyph):
    """Split a two-digit number at its weakest column near the middle and rejoin with DIGIT_GAP."""
    a = glyph.getchannel("A")
    w, h = glyph.size
    cols = [sum(a.getpixel((x, y)) for y in range(h)) for x in range(w)]
    lo, hi = w // 3, 2 * w // 3
    cut = min(range(lo, hi), key=lambda x: cols[x])
    left, right = glyph.crop((0, 0, cut, h)), glyph.crop((cut, 0, w, h))
    lb, rb = left.getchannel("A").getbbox(), right.getchannel("A").getbbox()
    left = left.crop((lb[0], 0, lb[2], h))
    right = right.crop((rb[0], 0, rb[2], h))
    out = Image.new("RGBA", (left.width + DIGIT_GAP + right.width, h), (0, 0, 0, 0))
    out.alpha_composite(left, (0, 0))
    out.alpha_composite(right, (left.width + DIGIT_GAP, 0))
    return out


def shadowed(glyph, scale=SCALE):
    """Scale up and put a strong black drop shadow (soft outline + offset) behind the digit."""
    g = glyph.resize((round(glyph.width * scale), round(glyph.height * scale)), Image.LANCZOS) if scale != 1 else glyph
    pad = 4
    canvas = Image.new("RGBA", (g.width + 2 * pad, g.height + 2 * pad), (0, 0, 0, 0))
    alpha = Image.new("L", canvas.size, 0)
    alpha.paste(g.getchannel("A"), (pad, pad))
    outline = alpha.filter(ImageFilter.MaxFilter(3)).filter(ImageFilter.GaussianBlur(1.2))
    drop = ImageChops.offset(alpha, 2, 2).filter(ImageFilter.GaussianBlur(1.5))
    shade = ImageChops.lighter(outline.point(lambda v: int(v * 0.85)), drop)
    canvas.putalpha(shade)                                      # black (rgb 0) with the shadow alpha
    canvas.alpha_composite(g, (pad, pad))
    return canvas


def respace(src, spec):
    out = Image.new("RGBA", src.size, (0, 0, 0, 0))
    for i in range(spec["n"]):
        x0 = spec["old_start"] + OLD_PITCH * i
        box = src.crop((x0 - 4, OLD_Y - 6, x0 + OLD_PITCH, OLD_Y + 36))
        bb = box.getchannel("A").getbbox()
        if not bb:
            continue
        glyph = box.crop(bb)
        if i >= 9:
            glyph = tighten(glyph)
        g = shadowed(glyph)
        bx = spec["new_start"] + PITCH * i
        out.alpha_composite(g, (bx + (BOX_W - g.width) // 2, BOX_Y + (BOX_H - g.height) // 2))
    return out


def erase(bg, box):
    """Fill a rectangle by blending the rows just above and below it, column by column."""
    x0, y0, x1, y1 = box
    px = bg.load()
    for x in range(x0, x1):
        top, bot = px[x, y0 - 1], px[x, y1]
        for y in range(y0, y1):
            t = (y - y0 + 1) / (y1 - y0 + 1)
            px[x, y] = tuple(round(top[c] * (1 - t) + bot[c] * t) for c in range(4))


def main():
    game, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    label = load(game, "SGCG200100")                 # "PAGE:" in the same lettering as the save screen's
    lb = label.getchannel("A").getbbox()
    label = shadowed(label.crop(lb), 1)                # same black shadow as the numbers

    for spec in [SAVE] + GALLERIES:
        for name in spec["imgs"]:
            save(respace(load(game, name), spec), out, name)
        print(f"{spec['imgs'][0]}: {spec['n']} pages from x={spec['new_start']}, pitch {PITCH}, box {BOX_W}x{BOX_H}")
    for name in SAVE_BGS:
        bg = load(game, name)
        erase(bg, SAVE_LABEL_BOX)
        bg.alpha_composite(label, (SAVE_LABEL_RIGHT - label.width, BOX_Y + (BOX_H - label.height) // 2))
        save(bg, out, name)
    # gallery "PAGE:" images (128x32, placed by the script): same lettering, now with the shadow
    for name in ("SGCG200100", "SGScene200100"):
        src = load(game, name)
        canvas = Image.new("RGBA", src.size, (0, 0, 0, 0))
        canvas.alpha_composite(label, (lb[0] - 4, (src.height - label.height) // 2))
        save(canvas, out, name)


if __name__ == "__main__":
    main()
