#!/usr/bin/env python3
"""Page number buttons on the Save/Load and CG/Scene gallery screens: bigger boxes, wider spacing, right-aligned.
Pairs with make_pagebuttons.py (which redraws the digits) and patch_usdtwnd.py --page-x/--page-pitch.

bitmap._bp (sysprg.arc): every page button is cut from its overlay with
    push16 base, push8 43, push8 i, mul, add, push8 80, push8 32, push8 32, sys 90.1f
  Save/Load: base 738, 12 pages -> base 588;  galleries (CG, Scene): base 824, 9 pages -> base 706;
  pitch 43 -> 56, box 32x32 -> 46x40. The gallery "PAGE:" label sits at x = 1064 - 43*pages -> 1082 - 56*pages.
omakecg._bp: gallery buttons are placed at 1168 + 43*(i - last) -> 1154 + 56*(i - last).
Usage: patch_pagebuttons.py <sysprg.arc> <out dir>"""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

PITCH, BOX_W, BOX_H = 56, 46, 40
BASES = {738: 588, 824: 706}


def script(arc, name):
    d = cbg.arc_entry(arc, name)
    return bytearray(cbg.dsc_decode(d) if d.startswith(b"DSC FORMAT 1.00") else d)


def main():
    arc, out = sys.argv[1], sys.argv[2]
    d = script(arc, "bitmap._bp")
    box = re.compile(rb"\x01(..)\x00\x2b(\x00.)\x22\x20\x00\x50\x00\x20\x00\x20\x90\x1f", re.S)
    count = {}
    for m in list(box.finditer(d)):
        base = int.from_bytes(m.group(1), "little")
        if base not in BASES:
            continue
        s = m.start()
        d[s + 1:s + 3] = BASES[base].to_bytes(2, "little")
        d[s + 4] = PITCH
        d[s + 12] = BOX_W
        d[s + 14] = BOX_H
        count[base] = count.get(base, 0) + 1
    assert count == {738: 12, 824: 18}, count
    label = bytes.fromhex("012804002b0428030802222100 50".replace(" ", ""))
    sites = [m.start() for m in re.finditer(re.escape(label), d)]
    assert len(sites) == 2, sites
    for s in sites:
        d[s + 1:s + 3] = (1082).to_bytes(2, "little")
        d[s + 4] = PITCH
    open(os.path.join(out, "bitmap._bp"), "wb").write(d)

    g = script(arc, "omakecg._bp")
    for off in (0x12e3, 0x133e):                       # pitch, push8 43
        o = 0x10 + off
        assert g[o:o + 2] == b"\x00\x2b", hex(off)
        g[o + 1] = PITCH
    o = 0x10 + 0x133b                                 # last button x, push16 1168
    assert g[o:o + 3] == b"\x01\x90\x04"
    g[o + 1:o + 3] = (1154).to_bytes(2, "little")
    open(os.path.join(out, "omakecg._bp"), "wb").write(g)
    print(f"bitmap._bp: {sum(count.values())} page boxes -> {BOX_W}x{BOX_H}, pitch {PITCH}; gallery labels moved")
    print("omakecg._bp: gallery pages pitch 56, last at 1154")


if __name__ == "__main__":
    main()
