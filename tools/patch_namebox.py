#!/usr/bin/env python3
"""Speaker names (msgwndctrl._bp, run on patch_msgwnd.py's output): bold, and set apart from the dialogue.
  0x28b   name font call 91.88: the 5th argument is the engine's bold flag (CreateFontA weight 700 vs 100)
  0x1fd   message window layer y (push16 628): --box-down moves the whole box (text + buttons) lower
  0x301 / 0x304   name layer y for the two window modes (push16 902 / 831): --name-up raises the name
Usage: patch_namebox.py <in> <out> [--box-down 10] [--name-up 16]"""
import argparse

CODE = 0x10


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("dst")
    ap.add_argument("--box-down", type=int, default=10)
    ap.add_argument("--name-up", type=int, default=16)
    ap.add_argument("--name-x", type=int, default=None, help="speaker name x in the message layer (game: 100)")
    ap.add_argument("--name-y", type=int, default=None, help="speaker name y in the message layer (game: 25)")
    ap.add_argument("--line-gap", type=int, default=None,
                    help="dialogue line spacing in %% of the font size above 100 (game: 34 = 134%%)")
    a = ap.parse_args()
    d = bytearray(open(a.src, "rb").read())

    def push16(off, orig, new):
        o = CODE + off
        assert d[o] == 0x01 and int.from_bytes(d[o + 1:o + 3], "little") == orig, hex(off)
        d[o + 1:o + 3] = new.to_bytes(2, "little")

    o = CODE + 0x28a
    assert d[o:o + 2] == b"\x00\x00" and d[o + 6:o + 8] == b"\x91\x88", "unexpected name font call"
    d[o + 1] = 1                                           # bold
    push16(0x1fd, 628, 628 + a.box_down)
    push16(0x301, 902, 902 + a.box_down - a.name_up)
    push16(0x304, 831, 831 + a.box_down - a.name_up)
    # speaker-name draws (x=100, y=25): msgwndctrl 0x72c / 0x745 here; the English patch's scrmsg._bp 0x357 too (patched separately)
    for off in (0x72c, 0x745):                    # both 92.9c name draws (x=100, y=25)
        o = CODE + off
        assert d[o:o + 4] == bytes.fromhex("00640019"), f"unexpected name position at {off:#x}"
        if a.name_x is not None:
            d[o + 1] = a.name_x
        if a.name_y is not None:
            d[o + 3] = a.name_y
    if a.line_gap is not None:
        # text-area height formula lines * (size * (100 + 34) / 100) + 8, both window modes
        for off in (0x0dc, 0x111):
            o = CODE + off
            assert d[o:o + 2] == b"\x00\x22", hex(off)
            d[o + 1] = a.line_gap
        # dialogue font 91.88: its line-spacing argument is read from the style table byte +3;
        # push the constant instead (same 16 bytes: push32 gap; push16 0, add; push16 0, add; push 0, add)
        o = CODE + 0x199
        assert d[o:o + 16] == bytes.fromhex("021050010002c41c0100200003200801"), "unexpected dialogue font call"
        d[o:o + 16] = (b"\x02" + a.line_gap.to_bytes(4, "little") + bytes.fromhex("01000020") * 2
                       + bytes.fromhex("000020"))
    open(a.dst, "wb").write(d)
    print(f"names bold; box +{a.box_down}px; name {a.name_up}px further above the text -> {a.dst}")


if __name__ == "__main__":
    main()
