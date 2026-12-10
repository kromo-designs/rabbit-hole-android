#!/usr/bin/env python3
"""Opening poem (sp0002b..sp0002l, the English patch's Graphic/CVTD frames): every frame is the plain sunflower
background (sp0002a) with one handwritten line. Lift the line off by its difference from the background, scale
it up (default 4x, capped so it fits the 1280 px frame), recentre it on the original line and composite it back.
Writes the engine's plain format. Quality is not a goal (user request: just bigger).
Usage: enlarge_poem.py <Graphic/CVTD> <out dir> [scale]"""
import os
import sys

from PIL import Image, ImageChops

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

# pages: frames that add lines to the same page share one scale and anchor, so earlier lines don't jump
PAGES = [["sp0002b", "sp0002c", "sp0002d"], ["sp0002e", "sp0002f", "sp0002g"], ["sp0002h", "sp0002h2"],
         ["sp0002i"], ["sp0002j", "sp0002j2"], ["sp0002k"]]   # sp0002l (author credit) stays original


def load(path):
    w, h, bpp, px = cbg.read(path)
    return Image.frombytes("RGBA", (w, h), px, "raw", "BGRA").convert("RGB")


def main():
    src, out = sys.argv[1], sys.argv[2]
    scale = float(sys.argv[3]) if len(sys.argv) > 3 else 4.0
    os.makedirs(out, exist_ok=True)
    bg = load(os.path.join(src, "sp0002a"))

    def text_mask(fr):
        diff = ImageChops.difference(fr, bg).convert("L")
        return diff.point(lambda v: 0 if v < 12 else min(255, (v - 12) * 4))

    # one size for the whole poem: the largest scale (up to `scale`) at which every page fits the frame
    loaded, boxes = {}, {}
    for page in PAGES:
        frames = {n: load(os.path.join(src, n)) for n in page}
        masks = {n: text_mask(f) for n, f in frames.items()}
        bb = [m.getbbox() for m in masks.values()]
        boxes[page[0]] = (min(b[0] for b in bb), min(b[1] for b in bb), max(b[2] for b in bb), max(b[3] for b in bb))
        loaded[page[0]] = (frames, masks)
    W, H = bg.size
    scale = min([scale] + [min((W - 40) / (b[2] - b[0]), (H - 40) / (b[3] - b[1])) for b in boxes.values()])
    print(f"common scale x{scale:.2f}")

    for page in PAGES:
        frames, masks = loaded[page[0]]
        x0, y0, x1, y1 = masks[page[-1]].getbbox()            # the full page
        for n in page[:-1]:
            b = masks[n].getbbox()
            x0, y0, x1, y1 = min(x0, b[0]), min(y0, b[1]), max(x1, b[2]), max(y1, b[3])
        W, H = bg.size
        s = min(scale, (W - 40) / (x1 - x0), (H - 40) / (y1 - y0))
        bw, bh = round((x1 - x0) * s), round((y1 - y0) * s)
        cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
        px = int(min(max(cx - bw / 2, 20), W - 20 - bw))
        py = int(min(max(cy - bh / 2, 20), H - 20 - bh))
        for n in page:
            text = frames[n].crop((x0, y0, x1, y1)).convert("RGBA")
            text.putalpha(masks[n].crop((x0, y0, x1, y1)))
            big = text.resize((bw, bh), Image.BICUBIC)
            res = bg.convert("RGBA")
            res.alpha_composite(big, (px, py))
            r, g, b, a = res.split()
            cbg.write_plain(os.path.join(out, n), W, H, Image.merge("RGBA", (b, g, r, a)).tobytes())
        print(f"{page}: page {x1 - x0}x{y1 - y0} -> x{s:.2f}")


if __name__ == "__main__":
    main()
