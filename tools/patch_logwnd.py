#!/usr/bin/env python3
"""Backlog (Script/CVTD/logwnd._bp): set the log's font size so lines word-wrapped for the dialogue box
reach across the log panel, up to the scroll bar, instead of stopping halfway.

The log's syscall 91.88 (text window font) pushes its size as push8 34 at code offset 0x1d1
(bytes '00 22' just before '00 64' = 100% line spacing). On the phone, log text measured 0.608x the
width of the same dialogue text at size 34; 53 gives ~0.95x, so a 1120px dialogue line ends near x=1160
(scroll bar at ~1211).

Usage: patch_logwnd.py <logwnd._bp in> <out> [--size 53]
"""
import argparse

CODE = 0x10
SIZE_AT = 0x1d1          # code offset of the push8 operand


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("dst")
    ap.add_argument("--size", type=int, default=53)
    a = ap.parse_args()
    d = bytearray(open(a.src, "rb").read())
    o = CODE + SIZE_AT
    assert d[o - 1:o + 1] == b"\x00\x22" and d[o + 1:o + 3] == b"\x00\x64" and d[o + 9:o + 11] == b"\x91\x88", \
        "unexpected logwnd._bp"
    d[o] = a.size
    open(a.dst, "wb").write(d)
    print(f"log font size 34 -> {a.size}: {a.dst}")


if __name__ == "__main__":
    main()
