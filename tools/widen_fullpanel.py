#!/usr/bin/env python3
"""Widen the full-screen text panel (Graphic/CVTD/SGMsgWnd990100, a plain 1280x960 32-bit bitmap after
recolor_msgwnd.py) so 1.5x text fits inside it.

The English patch's panel spans x 70-1209, y 70-895. Word-wrapped lines (tools/wrap_scripts.py) run up to
1140 px from the text's left edge, which the 1139 px wide panel cannot hold with any margin, so the text spilled
over its edges. The panel is stretched to the new bounds: its edges and rounded corners are copied pixel for
pixel and the flat middle is extended, so it looks the same, only bigger. The bottom stays where it is, since
the SAVE/LOAD button row is drawn inside it.

Pairs with patch_msgwnd.py --full-y 56 --full-lines 11 (text x 36, 1208 px wide: x 36-1244, y 56-812).

Usage: widen_fullpanel.py <panel in> <panel out> [left top right bottom]   (default 16 30 1263 895)
"""
import sys

W, H = 1280, 960
OLD = (70, 70, 1209, 895)   # left, top, right, bottom of the opaque panel (inclusive)
EDGE = 40                   # pixels from each side copied as they are (corners and border)


def axis(new_lo, new_hi, old_lo, old_hi, size):
    """Map each new coordinate to the old one it copies."""
    mid = (old_lo + old_hi) // 2
    out = []
    for v in range(size):
        if v < new_lo + EDGE:
            out.append(min(max(v - new_lo + old_lo, 0), size - 1))
        elif v > new_hi - EDGE:
            out.append(min(max(v - new_hi + old_hi, 0), size - 1))
        else:
            out.append(mid)
    return out


def main():
    src, dst = sys.argv[1], sys.argv[2]
    left, top, right, bottom = map(int, sys.argv[3:7]) if len(sys.argv) >= 7 else (16, 30, 1263, 895)
    data = open(src, "rb").read()
    if len(data) != 16 + W * H * 4 or data[0] | data[1] << 8 != W or data[2] | data[3] << 8 != H:
        sys.exit("expected a plain 1280x960 32-bit panel (run recolor_msgwnd.py first)")
    px = memoryview(data)[16:]
    xs = axis(left, right, OLD[0], OLD[2], W)
    ys = axis(top, bottom, OLD[1], OLD[3], H)
    out = bytearray(data[:16])
    for y in range(H):
        row = ys[y] * W
        for x in range(W):
            p = (row + xs[x]) * 4
            out += px[p:p + 4]
    open(dst, "wb").write(out)
    print(f"wrote {dst}: panel x {left}-{right}, y {top}-{bottom}")


if __name__ == "__main__":
    main()
