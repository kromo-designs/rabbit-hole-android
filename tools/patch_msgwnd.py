#!/usr/bin/env python3
"""Re-lay-out the dialogue box in the English patch's message-window script (Script/CVTD/msgwndctrl._bp)
for larger text. Pairs with tools/patch_bgi.py fontscale=F, which scales the font itself.

The script is BGI '_bp' bytecode (code starts at file offset 0x10). Its setup computes, for two
layouts (normal 4-line window and full-screen 14-line mode), inside a 1280x332 message layer:
    text x       = 100                        (push8 100)
    text y       = 67                         (normal window)
    text width   = 28 * 40 + 8                (push8 28 = character columns at a 40px pitch)
    text height  = lines * (34 * 134/100) + 8 (push8 34 = base font size; the other 34 is the 134% line spacing)
The name box is a 939x40 layer.

--scale is the same factor given to patch_bgi.py fontscale; heights grow with it.

The full-screen mode (14 lines from y 109 at 1x) sits in a 1280x960 layer and must fit it too.

Usage: patch_msgwnd.py <msgwndctrl._bp in> <out> --scale 1.5 [--x 36] [--columns 30] [--y 48] [--lines 4]
                       [--full-y 48] [--full-lines 12]
Every byte is checked against the original before it is changed.
"""
import argparse
import sys

CODE = 0x10  # code offset -> file offset
BASE_SIZE = 34

# (code offset of the push8 operand, original value, setting)
SITES = [
    (0x0bc, 100, "x"), (0x0f1, 100, "x"),
    (0x0ca, 28, "columns"), (0x0ff, 28, "columns"),
    (0x0d9, 34, "size"), (0x10e, 34, "size"),
    (0x0c3, 67, "y"),
    (0x0d7, 4, "lines"),
    (0x0f8, 109, "full_y"),     # full-screen text mode (1280x960 layer)
    (0x10c, 14, "full_lines"),
    (0x24b, 40, "name_h"), (0x24d, 40, "name_h"), (0x2af, 40, "name_h"), (0x2b1, 40, "name_h"),
    (0x16f, 117, "pitch"),   # syscall 90.85 last argument (dialogue window), probably character pitch %
    (0x1ca, 0, "style7"),    # syscall 91.88 last argument (dialogue font), meaning under test
]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("dst")
    ap.add_argument("--scale", type=float, default=1.0)
    ap.add_argument("--x", type=int, default=100)
    ap.add_argument("--columns", type=int, default=28)
    ap.add_argument("--y", type=int, default=67)
    ap.add_argument("--lines", type=int, default=4)
    ap.add_argument("--full-y", type=int, default=109)
    ap.add_argument("--full-lines", type=int, default=14)
    ap.add_argument("--pitch", type=int, default=117)
    ap.add_argument("--style7", type=int, default=0)
    ap.add_argument("--allow-overflow", action="store_true")
    a = ap.parse_args()
    size = int(BASE_SIZE * a.scale)
    values = {"size": size, "x": a.x, "columns": a.columns, "y": a.y, "lines": a.lines,
              "full_y": a.full_y, "full_lines": a.full_lines,
              "name_h": min(127, size * 134 // 100 + 2), "pitch": a.pitch, "style7": a.style7}
    height = a.lines * (size * 134 // 100) + 8
    if a.y + height > 332 and not a.allow_overflow:
        sys.exit(f"text area {a.y}+{height} exceeds the 332px message layer (--allow-overflow to accept a clipped 4th line)")
    full_height = a.full_lines * (size * 134 // 100) + 8
    if a.full_y + full_height > 960:
        # The engine rejects the window outright ("value given as the window's valid area is invalid") and the
        # scene breaks, so this is never allowed. v1.4 shipped 14 lines at 1.5x: 109 + 960 px.
        sys.exit(f"full-screen text area {a.full_y}+{full_height} exceeds the 960px layer: lower --full-lines or --full-y")
    for k, v in values.items():
        if not -128 <= v <= 127:
            sys.exit(f"{k}={v} does not fit a push8 operand")

    data = bytearray(open(a.src, "rb").read())
    for off, orig, key in SITES:
        p = CODE + off
        if data[p - 1] != 0x00:
            sys.exit(f"unexpected opcode {data[p-1]:#x} before {off:#x}")
        if data[p] != orig:
            sys.exit(f"unexpected value {data[p]} at {off:#x} (expected {orig}); start from the original file")
        data[p] = values[key] & 0xFF
    open(a.dst, "wb").write(data)
    print(f"wrote {a.dst}: font {size}px, x {a.x}, columns {a.columns}, y {a.y}, lines {a.lines} "
          f"(text height {height}), name box height {values['name_h']}")


if __name__ == "__main__":
    main()
