#!/usr/bin/env python3
"""Minimal disassembler for BGI '_bp' bytecode (code at file offset 0x10).
Operand sizes: 00:1 01:2 02:4 04/05/06:2 08-0b:1 0c:2 15:1; 0x80+ = syscall group + 1 byte; others none.
Usage: bpdis.py <file._bp> [start end]   (code offsets, hex)"""
import sys

OPLEN = {0x00: 1, 0x01: 2, 0x02: 4, 0x04: 2, 0x05: 2, 0x06: 2, 0x08: 1, 0x09: 1, 0x0a: 1, 0x0b: 1, 0x0c: 2, 0x15: 1}


def dis(d):
    hdr = int.from_bytes(d[0:4], "little")
    code = d[hdr:]
    i = 0
    while i < len(code):
        op = code[i]
        if op >= 0x80:
            yield i, f"sys {op:02x}.{code[i+1]:02x}", code[i:i+2]
            i += 2
            continue
        n = OPLEN.get(op, 0)
        arg = code[i+1:i+1+n]
        if n:
            v = int.from_bytes(arg, "little")
            txt = f"{op:02x} {v:#x} ({v})"
        else:
            txt = f"{op:02x}"
        yield i, txt, code[i:i+1+n]
        i += 1 + n


if __name__ == "__main__":
    d = open(sys.argv[1], "rb").read()
    lo = int(sys.argv[2], 16) if len(sys.argv) > 2 else 0
    hi = int(sys.argv[3], 16) if len(sys.argv) > 3 else 1 << 30
    for off, txt, raw in dis(d):
        if lo <= off < hi:
            print(f"{off:05x}  {raw.hex(' '):24s} {txt}")
