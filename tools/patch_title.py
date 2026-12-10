#!/usr/bin/env python3
"""Title screen (title._bp from sysprg.arc; a loose Script/CVTD copy overrides it): always show the EXTRA menu
and its Scene and Music entries. The script reads three saved unlock flags through helper calls and passes them
to the menu builder; each call (push id, call) is replaced by "push 1" (push16 1, push16/8 0, add - same length).
What is inside the galleries is untouched: CGs, scenes and tracks still unlock one by one as they are reached.

  0x342  flag 220 (first reader)  -> EXTRA button
  0x34e  flag 220 (second reader) -> Scene entry
  0x35a  flag 221                 -> Music entry
  (0x366 flag 101, left alone: likely the post-game "Knockin' on heaven's door" entry)

--skip-intros: start straight at the title menu. The QTO studio logo plays only if the "MakerLogo" script
exists (sys 80.34 file check at 0xfa); that check is replaced by a constant 0 (push 0, push 0, push 0,
add, add). The content-warning card (SGInfo990000, faded in and held up to 15 s, 0x64..0xef) is jumped over.

Usage: patch_title.py <sysprg.arc> <out> [--skip-intros]"""
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

CODE = 0x10
SITES = [(0x342, "01dc000607ff16"), (0x34e, "01dc0006fbfe16"), (0x35a, "01dd0006effe16")]
FORCE_ON = bytes.fromhex("01010001000020")   # push16 1, push16 0, add


INST = bytes.fromhex("02c0220100")        # global 0x122c0: particle instance (same slot the story uses)
# Handle of the loaded particle program. The story keeps it in a frame local ([fp+4]), but at the title's menu hook
# that slot belongs to the title script (using it crashed the menu: "Instruction $60"), so use a global no script touches.
PRG = bytes.fromhex("02bc220100")
G148 = bytes.fromhex("021050010001480120") + bytes.fromhex("0802")   # [0x15010 + 0x148]


def rel(at, target):
    return (target - at).to_bytes(2, "little", signed=True)


def add_glimmer(d, kind, p1, p2, fade_ms=1500):
    """Title-screen particles (--glimmer=KIND,P1,P2), drawn by the game's own particle controller
    (prtclctrl._bp, as the story's scrgrp1._bp does) on its own layer behind the menu.
      kinds: 0 snowfall (p1 view vector 0-2, p2 amount 0-22), 1 blizzard, 2 petals, 3 light motes
             (p1 speed 0-1, p2 amount), 4 embers.
    Start: hook the menu call at 0x424 ("06 ca 06 16"): create an instance if none exists, fade it in, then
    call the menu as before. Stop: hook the button dispatch at 0x735 ("04 2c 00 04 5c 00"): on any button,
    fade out, destroy (c0.01) and clear the instance - the menu hook starts it again when the menu returns.
    The new code and its two strings are appended to the script; all jumps and string pushes are relative."""
    base = len(d) - CODE
    out = bytearray()

    def here():
        return base + len(out)

    # strings first, code after them
    s_arc = here(); out += b"sysprg.arc\0"
    s_prt = here(); out += b"prtclctrl._bp\0"

    # ---- start (from 0x424) ----
    start = here()
    out += INST + b"\x08\x02"
    j_skip = len(out); out += b"\x06\0\0" + b"\x15\x00"          # instance exists -> skip creating
    a = here(); out += b"\x05" + rel(a, s_arc)
    a = here(); out += b"\x05" + rel(a, s_prt)
    out += bytes.fromhex("8040") + PRG + bytes.fromhex("0a02")         # load prtclctrl -> [PRG]
    out += bytes([0x00, kind, 0x00, p1, 0x00, p2]) + bytes.fromhex("010001") + bytes.fromhex("0001")
    out += PRG + bytes.fromhex("0802") + b"\x16"                       # fn1(kind, p1, p2, 256)
    out += INST + bytes.fromhex("0a02") + bytes.fromhex("8041")
    if fade_ms: out += INST + b"\x08\x02" + b"\x00\x00" + b"\x01" + fade_ms.to_bytes(2, "little") + bytes.fromhex("01fa00") \
        + b"\x00\x00" + G148 + bytes.fromhex("0071") + bytes.fromhex("9022")   # fade in
    skip_to = here()
    out[j_skip + 1:j_skip + 3] = rel(base + j_skip, skip_to)
    a = here(); out += b"\x06" + rel(a, 0xaee) + b"\x16"              # the original menu call
    a = here(); out += b"\x06" + rel(a, 0x428) + b"\x14"              # back

    # ---- stop (from 0x735) ----
    stop = here()
    out += INST + b"\x08\x02"
    j_none = len(out); out += b"\x06\0\0" + b"\x15\x01"           # no instance -> skip
    out += INST + b"\x08\x02" + bytes.fromhex("010001") + b"\x01" + (300).to_bytes(2, "little") \
        + bytes.fromhex("01fa00") + b"\x00\x00" + G148 + bytes.fromhex("0071") + bytes.fromhex("9022")
    out += INST + b"\x08\x02" + bytes.fromhex("c001")                 # destroy
    out += INST + b"\x00\x00" + bytes.fromhex("0902")                 # [0x122c0] = 0
    none_to = here()
    out[j_none + 1:j_none + 3] = rel(base + j_none, none_to)
    out += bytes.fromhex("042c00045c00")                               # the two replaced instructions
    a = here(); out += b"\x06" + rel(a, 0x73b) + b"\x14"

    o = CODE + 0x424
    assert d[o:o + 4] == bytes.fromhex("06ca0616"), "unexpected title._bp (menu call)"
    d[o:o + 4] = b"\x06" + rel(0x424, start) + b"\x14"
    o = CODE + 0x735
    assert d[o:o + 6] == bytes.fromhex("042c00045c00"), "unexpected title._bp (dispatch)"
    d[o:o + 6] = b"\x06" + rel(0x735, stop) + b"\x14" + b"\x00\x00"   # (never reached; jump returns past them)
    d += out
    d[4:8] = (len(d) - CODE).to_bytes(4, "little")      # header: size of code + data the engine loads


def main():
    d = cbg.arc_entry(sys.argv[1], "title._bp")
    if d.startswith(b"DSC FORMAT 1.00"):
        d = cbg.dsc_decode(d)
    d = bytearray(d)
    for off, orig in SITES:
        o, ob = CODE + off, bytes.fromhex(orig)
        assert d[o:o + len(ob)] == ob, f"unexpected title._bp at {off:#x}"
        d[o:o + len(ob)] = FORCE_ON
    skip = "--skip-intros" in sys.argv[3:]
    if skip:
        o = CODE + 0xfa                                   # push "data01xxx.arc", "MakerLogo", sys 80.34
        assert d[o:o + 8] == bytes.fromhex("052e1605391680 34".replace(" ", ""))
        d[o:o + 8] = bytes.fromhex("0000000000002020")
        o = CODE + 0x64                                   # SGInfo990000 card: jump to 0xef
        assert d[o:o + 4] == bytes.fromhex("01cf0e05")
        d[o:o + 4] = b"\x06" + (0xef - 0x64).to_bytes(2, "little") + b"\x14"
    glimmer = next((x.split("=", 1)[1] for x in sys.argv[3:] if x.startswith("--glimmer=")), None)
    if glimmer:
        add_glimmer(d, *(int(v) for v in glimmer.split(",")), **({"fade_ms": 0} if "--no-fade" in sys.argv else {}))
    open(sys.argv[2], "wb").write(d)
    print(f"title._bp: EXTRA, Scene, Music always shown{', intros skipped' if skip else ''} -> {sys.argv[2]}")


if __name__ == "__main__":
    main()
