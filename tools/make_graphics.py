#!/usr/bin/env python3
"""Original Rabbithole artwork (no game art): a dot-matrix tunnel - rings of dots shrinking towards a red
square, the "rabbit hole" - and the 5x7 dot wordmark the launcher uses. Pure Python (zlib PNG writer),
anti-aliased by exact dot coverage.

Writes into <res>: drawable-nodpi/launcher_banner.png (shown until the game folder is found)
and into <docs>: banner.png (README header), social-preview.png (1280x640), icon.png (512 px).
Usage: make_graphics.py <app/src/main/res> <docs dir>"""
import math
import os
import struct
import sys
import zlib

FONT = {
    'R': ["####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"],
    'A': [".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"],
    'B': ["####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."],
    'I': ["#####", "..#..", "..#..", "..#..", "..#..", "..#..", "#####"],
    'T': ["#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."],
    'H': ["#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"],
    'O': [".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."],
    'L': ["#....", "#....", "#....", "#....", "#....", "#....", "#####"],
    'E': ["#####", "#....", "#....", "####.", "#....", "#....", "#####"],
}
RED = (0x0A, 0x86, 0xD0)   # the loading bar's blue


class Canvas:
    def __init__(self, w, h, bg=(0, 0, 0, 255)):
        self.w, self.h = w, h
        self.px = [list(bg) for _ in range(w * h)]

    def blend(self, x, y, rgb, a):
        if a <= 0 or not (0 <= x < self.w and 0 <= y < self.h):
            return
        p = self.px[y * self.w + x]
        a = min(a, 1.0)
        oa = p[3] / 255
        na = a + oa * (1 - a)
        for c in range(3):
            p[c] = round((rgb[c] * a + p[c] * oa * (1 - a)) / na) if na else 0
        p[3] = round(na * 255)

    def dot(self, cx, cy, r, rgb, alpha=1.0):
        for y in range(int(cy - r - 1), int(cy + r + 2)):
            for x in range(int(cx - r - 1), int(cx + r + 2)):
                d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
                self.blend(x, y, rgb, alpha * max(0.0, min(1.0, r - d + 0.5)))

    def rect(self, x0, y0, x1, y1, rgb, radius=0.0):
        for y in range(int(y0), int(math.ceil(y1))):
            for x in range(int(x0), int(math.ceil(x1))):
                cx = min(max(x + 0.5, x0 + radius), x1 - radius)
                cy = min(max(y + 0.5, y0 + radius), y1 - radius)
                d = math.hypot(x + 0.5 - cx, y + 0.5 - cy) - radius if radius else 0
                cov = max(0.0, min(1.0, min(x + 1, x1) - max(x, x0))) * max(0.0, min(1.0, min(y + 1, y1) - max(y, y0)))
                self.blend(x, y, rgb, cov * max(0.0, min(1.0, 0.5 - d)) if radius else cov)

    def save(self, path):
        raw = bytearray()
        for y in range(self.h):
            raw.append(0)
            for p in self.px[y * self.w:(y + 1) * self.w]:
                raw += bytes(p)

        def chunk(t, d):
            return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
        os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", self.w, self.h, 8, 6, 0, 0, 0))
                               + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b""))


def tunnel(c, cx, cy, outer, rings=14, aspect=1.0, square=True, keepout=None):
    """Concentric rings of dots shrinking towards (cx, cy), brightest at the rim; red square at the bottom."""
    for k in range(rings):
        t = 0.80 ** k
        r = outer * t
        n = max(10, int(2 * math.pi * r / (outer * 0.055 * t ** 0.35 + 3)))
        size = max(0.7, outer * 0.016 * t ** 0.55)
        shade = 255 * (0.25 + 0.75 * t ** 0.8)
        twist = k * 0.17
        for i in range(n):
            a = twist + 2 * math.pi * i / n
            x, y = cx + math.cos(a) * r * aspect, cy + math.sin(a) * r
            if keepout and keepout[0] <= x <= keepout[2] and keepout[1] <= y <= keepout[3]:
                continue
            c.dot(x, y, size, (shade, shade, shade))
    if square:
        s = outer * 0.075
        c.rect(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2, RED, s * 0.2)


def wordmark(c, x, y, pitch, text="RABBITHOLE", rgb=(255, 255, 255)):
    for n, ch in enumerate(text):
        for row, bits in enumerate(FONT[ch]):
            for col, b in enumerate(bits):
                if b == "#":
                    c.dot(x + (n * 6 + col) * pitch + pitch / 2, y + row * pitch + pitch / 2, pitch * 0.4, rgb)
    rx = x + (len(text) * 6 - 1) * pitch + pitch * 2
    s = pitch * 1.9
    c.rect(rx, y + 7 * pitch - s, rx + s, y + 7 * pitch, RED, s * 0.2)
    return rx + s


def main():
    res, docs = sys.argv[1], sys.argv[2]

    # launcher banner (filters in BannerView recolour it: red & white / original / black & white)
    b = Canvas(1500, 480)
    tunnel(b, 1060, 240, 520, rings=16, aspect=1.25)
    b.save(os.path.join(res, "drawable-nodpi", "launcher_banner.png"))

    # app icons and docs/icon.png: drawn by tools/icon/RabbitIcon.java

    # repository artwork
    # repository artwork: the wordmark alone on a transparent layer per size; tools/RepoArt.java lays it over
    # the "Down the Rabbit-Hole" chapter card from the game (dayyk0720) to make docs/banner.png and
    # docs/social-preview.png
    layers = sys.argv[3] if len(sys.argv) > 3 else None
    if layers:
        for name, (w, h) in (("banner", (1500, 480)), ("social-preview", (1280, 640))):
            s = Canvas(w, h, (0, 0, 0, 0))
            p = h / (84 if name == "banner" else 64)     # banner: small enough to clear the CG's own title
            wordmark(s, w * 0.04, h - h * 0.09 - 7 * p, p)
            s.save(os.path.join(layers, "wordmark-" + name + ".png"))
    print("done")


if __name__ == "__main__":
    main()
