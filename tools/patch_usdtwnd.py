#!/usr/bin/env python3
"""Save/Load screen script (usdtwnd._bp from sysprg.arc; a loose Script/CVTD copy overrides it):
  --gold RRGGBB   colour of the slot date text (original 805000, a dark brown-gold)
  --width N       second size argument of the date's text call 91.9d (original 200; pairs with height 26)
  --page-x X --page-pitch P   page number buttons at x = X + P*i (original 738, 43; see make_pagebuttons.py)
Usage: patch_usdtwnd.py <sysprg.arc> <out> [--gold f2c14e] [--width 150]"""
import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

CODE = 0x10
GOLD_AT = 0x0a8b                 # 02 00 50 80 00  push32 0x805000
WIDTH_AT = [0x0aae, 0x0af1]      # 00 1a 01 c8 00  push8 26, push16 200   (two 91.9d calls)
PAGE_AT = 0x0889                 # 01 e2 02 00 2b  push16 738, push8 43   (page button x = 738 + 43*i)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("arc")
    ap.add_argument("out")
    ap.add_argument("--gold", default="805000")
    ap.add_argument("--width", type=int, default=200)
    ap.add_argument("--page-x", type=int, default=738)
    ap.add_argument("--page-pitch", type=int, default=43)
    a = ap.parse_args()
    d = cbg.arc_entry(a.arc, "usdtwnd._bp")
    if d.startswith(b"DSC FORMAT 1.00"):
        d = cbg.dsc_decode(d)
    d = bytearray(d)
    o = CODE + GOLD_AT
    assert d[o:o + 5] == bytes.fromhex("0200508000"), "unexpected usdtwnd._bp (gold)"
    d[o + 1:o + 5] = int(a.gold, 16).to_bytes(4, "little")
    # The date colour is select(save mode ? 0x000080 navy : gold) - navy is unreadable on the black slots.
    # "push16 0x80; push32 gold; select" -> "push 0; mul; push32 gold; add" (same 9 bytes): gold in both modes.
    o = CODE + GOLD_AT - 3
    assert d[o:o + 3] == bytes.fromhex("018000") and d[o + 8] == 0x40, "unexpected usdtwnd._bp (save colour)"
    d[o:o + 9] = bytes.fromhex("000022") + b"\x02" + int(a.gold, 16).to_bytes(4, "little") + b"\x20"
    for w in WIDTH_AT:
        o = CODE + w
        assert d[o:o + 5] == bytes.fromhex("001a01c800"), "unexpected usdtwnd._bp (width)"
        d[o + 3:o + 5] = a.width.to_bytes(2, "little")
    o = CODE + PAGE_AT
    assert d[o:o + 5] == bytes.fromhex("01e202002b"), "unexpected usdtwnd._bp (pages)"
    d[o + 1:o + 3] = a.page_x.to_bytes(2, "little")
    d[o + 4] = a.page_pitch
    open(a.out, "wb").write(d)
    print(f"usdtwnd._bp: gold {a.gold}, width {a.width}, pages x={a.page_x} pitch {a.page_pitch} -> {a.out}")


if __name__ == "__main__":
    main()
