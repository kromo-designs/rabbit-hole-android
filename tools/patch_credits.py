#!/usr/bin/env python3
"""Shorten the ending credits (staff roll) so they pass in seconds instead of ~5 laggy minutes.

Each ending script (data01999.arc: end1-1kt, end2km, ...; end3zk also has an English copy in Script/CVTD) plays its
song, then scrolls two layers with command 0x308 (move layer over time): the tall staff roll (layer 0) and the end
logo (layer 1, which settles mid-screen), and waits with 0x113 until the song ends. The scripts are BGI 'Buriko'
bytecode: 32-bit words, "00 n" pushes n, other words are commands that pop their arguments.

Only those three numbers change; songs, fades and the return to the title are untouched. The scroll distances stay the
same, so the logo still ends in the same place. Output: loose copies (Script/CVTD/<name>) that override the archive.

Usage: patch_credits.py <game dir> <out dir> [dir of processed scripts to start from]"""
import os
import struct
import sys

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

ENDINGS = ["end1-1kt", "end1-1true", "end1-2", "end2km", "end2true", "end3zk", "end4true", "end5true", "end7suba"]
ONE_ARG = {0x00, 0x01, 0x02, 0x03, 0x04, 0x08, 0x09, 0x0a, 0x10, 0x11, 0x14, 0x15, 0x16, 0x1a, 0x1b, 0x1c}
MOVE, WAIT = 0x308, 0x113
SCROLL_MS, HOLD_MS = 8000, 3000          # staff roll passes in ~8 s, then the logo holds 3 s


def new_timings(scrolls, wait):
    """scrolls: the scroll durations in ms, one per layer (the longest is the staff roll, the logo arrives a bit
    earlier); wait: how long the script waits after starting them (ms), i.e. when the fade-out begins.
    Returns (new_scrolls, new_wait) in the same shape."""
    # The logo is the scroll that ends just before the wait (the longest one that fits inside it); bring it in over
    # SCROLL_MS, scale every other move by the same factor so the layers stay in step, then hold the logo HOLD_MS.
    logo = max([s for s in scrolls if s <= wait] or [wait])
    f = SCROLL_MS / logo
    return [max(500, s * f) for s in scrolls], SCROLL_MS + HOLD_MS


def script(game, name, prefer=None):
    p = os.path.join(prefer, name) if prefer and os.path.exists(os.path.join(prefer, name)) else os.path.join(game, "Script", "CVTD", name)
    if os.path.exists(p):
        d = open(p, "rb").read()
    else:
        d = cbg.arc_entry(os.path.join(game, "data01999.arc"), name)
    return bytearray(cbg.dsc_decode(d) if d.startswith(b"DSC FORMAT 1.00") else d)


def find(d):
    """Byte offsets of the duration pushed for each 0x308 move (move(layer, duration, ...)), and of the argument of
    the first 0x113 wait after them. Pushes are collected per statement: a command or line marker ends one."""
    base = 28 + struct.unpack_from("<I", d, 28)[0]
    n = (len(d) - base) // 4
    w = struct.unpack_from("<%dI" % n, d, base)
    i, pushes, moves = 0, [], []
    while i < n:
        op = w[i]
        if op == 0x00:
            pushes.append(base + 4 * (i + 1))
        elif op == MOVE and len(pushes) >= 2:
            moves.append(pushes[1])
        elif op == WAIT and moves and pushes:
            return moves, pushes[0]
        elif op == 0xf4:
            break
        if op == 0x7f:
            pushes = []
            i += 3
            continue
        if op not in (0x00, 0x03) and op != 0x22:          # 0x22 negates the value on the stack, keep collecting
            pushes = [] if op in (MOVE, WAIT) or op >= 0x100 else pushes
        i += 2 if op in ONE_ARG else 1
    return moves, None


def main():
    game, out = sys.argv[1], sys.argv[2]
    prefer = sys.argv[3] if len(sys.argv) > 3 else None   # already-processed copies (e.g. engine/Script-x15, word-wrapped)
    os.makedirs(out, exist_ok=True)
    for name in ENDINGS:
        d = script(game, name, prefer)
        moves, wait = find(d)
        if len(moves) < 1 or wait is None:
            print(f"{name}: no staff roll found, left alone")
            continue
        old = [struct.unpack_from("<I", d, o)[0] for o in moves]
        old_wait = struct.unpack_from("<I", d, wait)[0]
        new, new_wait = new_timings(old, old_wait)
        for o, v in zip(moves, new):
            struct.pack_into("<I", d, o, int(v))
        struct.pack_into("<I", d, wait, int(new_wait))
        open(os.path.join(out, name), "wb").write(d)
        print(f"{name}: scroll {old} -> {[int(v) for v in new]} ms, wait {old_wait} -> {int(new_wait)} ms")


if __name__ == "__main__":
    main()
