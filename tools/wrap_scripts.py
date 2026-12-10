#!/usr/bin/env python3
"""Word-wrap the English patch's story scripts for the enlarged, proportional dialogue text.

The BGI message renderer wraps character by character, so with proportional letters words get split
("thi / s"). This tool measures each English string with the real font metrics and replaces the space
at each break point with a line feed (0x0A), which the renderer treats as a hard break. It is a
same-length edit, so no offsets inside the compiled script change.

Metrics (calibrated on the phone at 1.5x, 51px font): glyph ink width * 0.0424 px/unit + 8.2px gap
per character (engine default gap = size/6; use --gap-div with patch_bgi.py gap=N);
usable line width ~1140px. Both scale linearly with --scale.

Usage: wrap_scripts.py <Script/CVTD dir> <out dir> <font.otf> --scale 1.5 [--width 1130]
Only strings that are mostly printable ASCII, contain spaces and are wider than the line are touched.
"""
import argparse
import os
import re

from fontTools.pens.boundsPen import BoundsPen
from fontTools.ttLib import TTFont

K_AT_15 = 0.0424      # px per font unit at 1.5x (51px)
GAP_AT_15 = 8.2       # px of spacing per character at 1.5x
FULL_PITCH_AT_15 = 51 * 1.17
ROUND_AT_15 = 1.15    # px per character: glyph ink boxes round up to whole pixels on screen (measured)


class Metrics:
    def __init__(self, font_path, scale):
        f = TTFont(font_path)
        self.cmap = f.getBestCmap()
        self.gs = f.getGlyphSet()
        self.hmtx = f["hmtx"]
        r = scale / 1.5
        self.k, self.gap, self.full = K_AT_15 * r, GAP_AT_15 * r, FULL_PITCH_AT_15 * r
        self.round = ROUND_AT_15 * r
        self.cache = {}

    def char(self, c):
        if c in self.cache:
            return self.cache[c]
        cp = ord(c)
        if cp == 0x20:
            w = self.hmtx[self.cmap[0x20]][0] * self.k + self.gap
        elif cp in self.cmap:
            bp = BoundsPen(self.gs)
            self.gs[self.cmap[cp]].draw(bp)
            b = bp.bounds
            w = ((b[2] - b[0]) if b else self.hmtx[self.cmap[cp]][0]) * self.k + self.gap
        else:
            w = self.full
        self.cache[c] = w
        return w

    def width(self, s):
        return sum(self.char(c) for c in s)


PIECE = re.compile(rb"(?<=\x00)[\x0a\x20-\x7e\x81-\xfc\x40-\xfc]+(?=\x00)")


def message_groups(data):
    """Yield lists of (start, end, text) string pieces that form one on-screen message.

    The patch splits some lines into consecutive strings for dramatic pacing
    ('"All a woman needs in life are', ' cigarettes,', ' a roof,', ' and', ...). They sit next to each
    other in the string table and every continuation starts with a space, so a piece that begins with a
    space and directly follows the previous piece (one NUL apart) continues the same message.
    """
    group = []
    prev_end = None
    for mt in PIECE.finditer(data):
        try:
            text = mt.group().decode("cp932")
        except UnicodeDecodeError:
            if group:
                yield group
            group, prev_end = [], None
            continue
        if group and text.startswith(" ") and prev_end is not None and mt.start() == prev_end + 1:
            group.append((mt.start(), mt.end(), text))
        else:
            if group:
                yield group
            group = [(mt.start(), mt.end(), text)]
        prev_end = mt.end()
    if group:
        yield group


def wrap(text, m, limit, avoid=()):
    """Greedy word wrap. Returns the text with some spaces replaced by '\n' (same length).
    Spaces at indices in `avoid` (the leading space of a continuation piece) are never turned into line
    breaks: the backlog drops a line feed at the start of a piece, which glued words together ('roof,and')."""
    out = list(text)
    line_w = 0.0
    last_space = None          # index of the last space on the current line
    width_at_space = 0.0       # line width up to (not including) that space
    for i, c in enumerate(text):
        if c == "\n":
            line_w, last_space = 0.0, None
            continue
        w = m.char(c)
        if c == " " and i not in avoid:
            last_space, width_at_space = i, line_w
        if line_w + w > limit and last_space is not None and c != " ":
            out[last_space] = "\n"
            line_w = line_w - width_at_space - m.char(" ")
            last_space = None
        line_w += w
    return "".join(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("dst")
    ap.add_argument("font")
    ap.add_argument("--scale", type=float, default=1.5)
    ap.add_argument("--width", type=float, default=1120,
                    help="real on-screen limit is ~1140px; keep a margin so the engine never force-breaks a word")
    ap.add_argument("--gap-div", type=float, default=6, help="same N as patch_bgi.py gap=N (engine default 6)")
    a = ap.parse_args()
    m = Metrics(a.font, a.scale)
    m.gap = m.gap * 6.0 / a.gap_div + m.round
    os.makedirs(a.dst, exist_ok=True)
    total_files = total_lines = 0
    for name in sorted(os.listdir(a.src)):
        path = os.path.join(a.src, name)
        data = bytearray(open(path, "rb").read())
        if not data.startswith(b"BurikoCompiledScriptVer1.00"):
            continue
        changed = 0
        for group in message_groups(bytes(data)):
            text = "".join(t for _, _, t in group)
            ascii_ratio = sum(1 for c in text if ord(c) < 0x80) / len(text)
            if ascii_ratio < 0.9 or text.count(" ") < 2 or m.width(text) <= a.width:
                continue
            starts, pos = set(), 0
            for _, _, piece in group:
                starts.add(pos)
                pos += len(piece)
            new = wrap(text, m, a.width, starts)
            if new == text:
                continue
            pos = 0
            for start_off, end_off, piece in group:
                chunk = new[pos:pos + len(piece)].encode("cp932")
                pos += len(piece)
                assert len(chunk) == end_off - start_off
                data[start_off:end_off] = chunk
            changed += 1
        if changed:
            open(os.path.join(a.dst, name), "wb").write(data)
            total_files += 1
            total_lines += changed
    print(f"wrapped {total_lines} messages in {total_files} scripts -> {a.dst}")


if __name__ == "__main__":
    main()
