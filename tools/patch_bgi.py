#!/usr/bin/env python3
"""Patch BGI.exe (Subarashiki Hibi FVHD, 1,216,512 bytes) for phone-friendly English text.

Each patch checks the original bytes first and refuses to touch anything unexpected.

  proportional  In the text layout routine (0x409b90), single-byte characters normally advance by a
                fixed half cell (0x409d0e: mov eax,edi / cdq / sub / sar / mov [esp+3c],eax).
                The engine already has a proportional path used when its outline option is on
                (0x409ce6: measure the glyph's ink box, align it, gap from 0x409ac0). We jump into
                that path for single-byte characters, so English letters advance by their real
                width. Double-byte (Japanese) text keeps its fixed full-width pitch.

  proportional_msg  Same idea in the message-window renderer (0x43b350, dialogue with typing effect):
                at 0x43cd3d single-byte characters take a fixed half pitch; jump instead into its
                proportional path at 0x43cc9f (glyph ink box via 0x409e10, spacing split around it).

  fontscale=F   Syscall 91.88 (set a text window's font: dialogue, names, backlog...) passes the font
                size to the engine at 0x48c5df (mov edx,[ebp-0x108]). Redirect it through a code
                cave in int3 padding at 0x46bfd8 that computes edx = size * NUM >> SH (F = 1.5 or 2),
                so every text window drawn this way is scaled, layout included.

  gap=N         Letter gap of the proportional path = size*pct/100 * G >> 16, with the global G at
                0x50f6d4 initialised to 0x2aaa (size/6). gap=N sets G for size/N (e.g. gap=10).

  textgrey=RRGGBB  The message renderer (0x43b350) receives the text colour in [ebp+0x2c] as 0xRRGGBB.
                Hook its prologue (0x43b353, 5 bytes) into a cave in the .text slack at 0x4e2ce0
                (the section's VirtualSize is raised to its raw size so the bytes are mapped):
                pure black becomes RRGGBB; every other colour is left alone.

Usage: patch_bgi.py <BGI.exe in> <BGI.exe out> [patch ...]   (default: proportional proportional_msg)
"""
import struct
import sys

TEXT_RAW_DELTA = None  # computed from the PE header


def va_to_off(data, va):
    pe = struct.unpack("<I", data[0x3c:0x40])[0]
    nsec = struct.unpack("<H", data[pe + 6:pe + 8])[0]
    optsz = struct.unpack("<H", data[pe + 20:pe + 22])[0]
    for i in range(nsec):
        s = pe + 24 + optsz + i * 40
        vs, sva, rs, ro = struct.unpack("<IIII", data[s + 8:s + 24])
        if sva <= va - 0x400000 < sva + rs:
            return va - 0x400000 - sva + ro
    raise ValueError(hex(va))


PATCHES = {
    "proportional": [
        # (va, original bytes, new bytes)
        (0x409d0e, bytes.fromhex("8bc7992bc2d1f88944243c"), bytes.fromhex("ebd6") + b"\x90" * 9),
    ],
    # Text decoration (drop shadow) in the message renderer: style+0xC is its colour, read at 0x43cdf2 and
    # 0x43cf05; force black (xor reg,reg). Its strength is 0x100 - style+0x10 at 0x43cf27.
    # The message window uses decoration type 1: a black copy of the glyph in a glyph-sized (unpadded) bitmap,
    # so any spread is cut off at the glyph box. Send type 1 down the type-2 path instead: padded halo bitmap
    # (setup 0x43b5fb -> the 2r padding branch) and the coverage-sum halo (draw 0x43cdae -> 0x43cdbb).
    # Pair with halo=R,K.
    "type1halo": [
        (0x43b5fb, bytes.fromhex("7426"), bytes.fromhex("7403")),
        (0x43cdae, bytes.fromhex("0f8425010000"), bytes.fromhex("0f8407000000")),
    ],
    # Decoration type 0 (none) -> the type-1 shadow block, with the radius padding for every type.
    "type0shadow": [
        (0x43b5fb, bytes.fromhex("7426"), bytes.fromhex("eb26")),
        (0x43cda7, bytes.fromhex("0f84ab010000"), bytes.fromhex("0f842c010000")),
    ],
    "shadowblack": [
        (0x43cdf2, bytes.fromhex("8b510c"), bytes.fromhex("31d290")),
        (0x43cf05, bytes.fromhex("8b4e0c"), bytes.fromhex("31c990")),
    ],
    "proportional_msg": [
        (0x43cd3d, bytes.fromhex("8b8424a0000000992bc2d1f8"), bytes.fromhex("e95dffffff") + b"\x90" * 7),
    ],
}


FONT_SITE, CAVE = 0x48c5df, 0x46bfd8
SCALES = {"1.5": (3, 1), "2": (4, 1), "1.25": (5, 2), "1.75": (7, 2)}


def fontscale_patch(factor):
    num, sh = SCALES[factor]
    cave = (bytes.fromhex("6b95f8feffff") + bytes([num])      # imul edx, [ebp-0x108], num
            + bytes.fromhex("c1fa") + bytes([sh])              # sar edx, sh
            + b"\xe9" + struct.pack("<i", (FONT_SITE + 6) - (CAVE + 15)))   # jmp back
    site = b"\xe9" + struct.pack("<i", CAVE - (FONT_SITE + 5)) + b"\x90"
    return [(FONT_SITE, bytes.fromhex("8b95f8feffff"), site), (CAVE, b"\xcc" * len(cave), cave)]


GREY_SITE, GREY_CAVE = 0x43b353, 0x4e2ce0
TEXT_HDR_VSIZE_OFF = 0x210 + 8   # .text section header, VirtualSize field (file offset)


def textgrey_patch(rgb):
    c = int(rgb, 16) & 0xFFFFFF
    cave = (b"\x50"                                   # push eax
            + bytes.fromhex("8b452c")                  # mov eax, [ebp+0x2c]
            + bytes.fromhex("a9ffffff00")              # test eax, 0xffffff
            + bytes.fromhex("7508")                    # jnz +8 (skip)
            + b"\x0d" + struct.pack("<I", c)           # or eax, RRGGBB
            + bytes.fromhex("89452c")                  # mov [ebp+0x2c], eax
            + b"\x58"                                   # pop eax
            + bytes.fromhex("83e4f8")                  # and esp, -8   (relocated)
            + bytes.fromhex("6aff"))                   # push -1       (relocated)
    cave += b"\xe9" + struct.pack("<i", (GREY_SITE + 5) - (GREY_CAVE + len(cave) + 5))
    site = b"\xe9" + struct.pack("<i", GREY_CAVE - (GREY_SITE + 5))
    return [(GREY_SITE, bytes.fromhex("83e4f86aff"), site), (GREY_CAVE, b"\x00" * len(cave), cave)]


OUTLINE_START, OUTLINE_BODY, OUTLINE_END = 0x43ced9, 0x43cee7, 0x43cf58
OUTLINE_CAVE, CAVE_LIMIT = 0x4e2d00, 0x4e2e00


def outlinedrop_patch(data, offsets):
    """Message text shadow (decoration type 1). Type 1 composites a black copy of the glyph into the
    character's cell at the glyph position (composite 0x40a8a0: x = first stack argument, y = edi) - drawn
    once, in place, it is invisible. The block 0x43ced9..0x43cf58 that builds and composites that copy is
    copied into the .text slack as a subroutine taking (dx, dy) on the stack: every [esp+N] operand moves by 12
    (return address + 2 arguments), calls are relocated, and dx / dy are added to the composite x / y. The
    original block becomes "push dy; push dx; call; add esp,8" per offset, then a jump to the glyph drawing.
    The cell is only padded by the decoration radius, so pair with halo=R,... (R >= 2*max offset) or the
    shifted copies are clipped at the cell edge. Opacity per pass: shadowalpha= (copied from the patched code)."""
    import capstone
    md = capstone.Cs(capstone.CS_ARCH_X86, capstone.CS_MODE_32)
    md.detail = True
    SHIFT = 12
    start = va_to_off(data, OUTLINE_START)
    body = bytearray()
    for ins in md.disasm(bytes(data[start:va_to_off(data, OUTLINE_END)]), OUTLINE_START):
        b = bytearray(ins.bytes)
        if ins.mnemonic == "call":
            b[1:5] = struct.pack("<i", int(ins.op_str, 16) - (OUTLINE_CAVE + len(body) + 5))
        else:
            for op in ins.operands:
                if op.type == capstone.x86.X86_OP_MEM and op.mem.base == capstone.x86.X86_REG_ESP:
                    do, ds = ins.disp_offset, ins.disp_size
                    v = int.from_bytes(b[do:do + ds], "little", signed=True) + SHIFT
                    b[do:do + ds] = v.to_bytes(ds, "little", signed=True)
        body += b
        # after "mov eax,[esp+0x68]" (composite x) and "mov edi,[esp+0x9c]" (composite y), one push is live
        if ins.address == 0x43cf1c:
            body += bytes.fromhex("03442408")             # add eax, [esp+8]   (dx)
        elif ins.address == 0x43cf20:
            body += bytes.fromhex("037c240c")             # add edi, [esp+0xc] (dy)
    body += b"\xc3"                                       # ret
    assert OUTLINE_CAVE + len(body) <= CAVE_LIMIT, hex(OUTLINE_CAVE + len(body))
    site = bytearray()
    for dx, dy in offsets:
        site += bytes([0x6a, dy & 0xFF, 0x6a, dx & 0xFF])  # push dy; push dx
        site += b"\xe8" + struct.pack("<i", OUTLINE_CAVE - (OUTLINE_START + len(site) + 5))
        site += bytes.fromhex("83c408")                    # add esp, 8
    site += b"\xe9" + struct.pack("<i", OUTLINE_END - (OUTLINE_START + len(site) + 5))
    assert OUTLINE_START + len(site) <= OUTLINE_END, len(site)
    orig = bytes(data[start:start + len(site)])
    assert orig.startswith(bytes.fromhex("8b9424b0000000")), "unexpected outline block"
    return [(OUTLINE_START, orig, bytes(site)), (OUTLINE_CAVE, b"\x00" * len(body), bytes(body))]


# Halo: a ring of radius 2 around the glyph plus a drop shadow down-right, drawn under the in-place outline.
HALO = [(3, 3), (2, 2), (-2, -2), (2, -2), (-2, 2), (2, 0), (-2, 0), (0, 2), (0, -2)]


def halo_patch(radius, soft):
    """Dialogue text shadow (decoration type 2, the one the message window uses): a halo made by summing the
    glyph's coverage over a (2r+1)^2 box around each pixel (0x439210), drawn into a bitmap padded by r.
      radius: r is normally style% of the font size (about 1 px here); force it to `radius` (0x43b5a8, 0x43b5d7).
      soft:   the sum saturated straight to 255 (a hard dilation); divide it by 2^soft first so the halo fades
              out at its edge (0x43930f..0x439325, keeping 0x43931b - a jump target - an instruction start;
              clamp = "cmp ah,0 / je / mov al,0xff", the sum stays below 64K and only al is kept afterwards).
      plus full opacity for the halo (0x43ce8a: ecx = 0xff instead of 0x100 - transparency; 0x100 itself is
      taken as an 8-bit value and draws nothing)."""
    r = struct.pack("<I", radius)
    soften = (bytes.fromhex("8b4df8") + bytes.fromhex("8b45fc") + bytes.fromhex("c1e8") + bytes([soft])
              + bytes.fromhex("eb04") + b"\x90" + bytes.fromhex("8b45fc")
              + bytes.fromhex("80fc00") + bytes.fromhex("7402") + bytes.fromhex("b0ff"))
    assert len(soften) == 22
    return [
        (0x43b5a8, bytes.fromhex("85c97f09b901000000894c2464"), b"\xb9" + r + bytes.fromhex("894c2464") + b"\x90" * 4),
        (0x43b5d7, bytes.fromhex("85c07f0cb80100000089842498000000"), b"\xb8" + r + bytes.fromhex("89842498000000") + b"\x90" * 4),
        (0x43930f, bytes.fromhex("817dfc000100008b4df873058b45fceb05b8ff000000"), soften),
        (0x43ce8a, bytes.fromhex("b9000100002b4a10"), bytes.fromhex("b9ff000000") + b"\x90\x90\x90"),   # opacity 0xff (0x100 wraps to 0)
    ]


LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
# Hair hues from the CONFIG voice icons (SGCnfgWnd0200xx), pushed to strong saturation / high lightness for
# contrast on the dark box, and spread apart where hair colours are close (Yuki chestnut-amber vs Ayana's red,
# Hasaki's brown and Kimika's light brown).
NAME_COLOURS = {"Yuki": 0xd2b2a8, "Zakuro": 0x8fa8ff, "Kagami": 0xd59cff, "Tsukasa": 0xff9fd8,
                "Ayana": 0xff7f9a, "Kimika": 0xf6e08a, "Hasaki": 0xc9956e, "Takuji": 0xc49a68,
                "Tomosane": 0xc9d3e3}
NAME_PALETTE = [0x8ccfff, 0xffb25c, 0xc8a2ff, 0x9fe09f, 0xff9fcf, 0xffe07a, 0xff8f86, 0x7fe3d6]


def name_key(name):
    """First two bytes of a bold name (tools/bold_names.py codes) as the little-endian word the cave reads."""
    b = [0xA1 + LETTERS.index(c) for c in name[:2]]
    return b[0] | (b[1] << 8)


def textcolour_patch(rgb):
    """textgrey + speaker-name colours, in one cave at the renderer prologue (0x43b353; string = [ebp+0xc],
    colour = [ebp+0x2c]). Default-black text becomes RGB; a string starting with a bold-name code (0xA1..0xD4,
    see bold_names.py) gets its character's colour (NAME_COLOURS by first two letters, else NAME_PALETTE by a
    hash of them). The alpha byte of the colour is kept."""
    c = int(rgb, 16) & 0xFFFFFF
    out = bytearray()
    labels, fix8, fixabs = {}, [], []

    def emit(h):
        out.extend(bytes.fromhex(h.replace(" ", "")))

    def j8(op, label):                      # short jump, patched later
        out.append(op)
        fix8.append((len(out), label))
        out.append(0)

    emit("50 8b452c a9ffffff00 7508") ; out += b"\x0d" + struct.pack("<I", c) ; emit("89452c")
    emit("56 51 8b750c 0fb70e 80f9a1"); j8(0x72, "done")
    emit("80f9d4"); j8(0x77, "done")
    out.append(0xbe); fixabs.append((len(out), "table")); out += b"\0\0\0\0"     # mov esi, table
    labels["loop"] = len(out)
    emit("66833e00"); j8(0x74, "hash")
    emit("663b0e"); j8(0x74, "found")
    emit("83c606"); j8(0xeb, "loop")
    labels["found"] = len(out); emit("8b4602"); j8(0xeb, "setc")
    labels["hash"] = len(out); emit("0fb6c1 02c5 83e007 8b0485"); fixabs.append((len(out), "palette")); out += b"\0\0\0\0"
    labels["setc"] = len(out); emit("8b4d2c 81e1000000ff 09c1 894d2c")
    labels["done"] = len(out); emit("59 5e 58 83e4f8 6aff")
    out += b"\xe9" + struct.pack("<i", (GREY_SITE + 5) - (GREY_CAVE + len(out) + 5))
    labels["table"] = len(out)
    for name, col in NAME_COLOURS.items():
        out += struct.pack("<HI", name_key(name), col)
    out += b"\0\0"
    labels["palette"] = len(out)
    for col in NAME_PALETTE:
        out += struct.pack("<I", col)
    for pos, label in fix8:
        rel = labels[label] - (pos + 1)
        assert -128 <= rel < 128, label
        out[pos] = rel & 0xFF
    for pos, label in fixabs:
        out[pos:pos + 4] = struct.pack("<I", GREY_CAVE + labels[label])
    assert GREY_CAVE + len(out) <= 0x4e2e00, hex(GREY_CAVE + len(out))
    site = b"\xe9" + struct.pack("<i", GREY_CAVE - (GREY_SITE + 5))
    return [(GREY_SITE, bytes.fromhex("83e4f86aff"), site), (GREY_CAVE, b"\x00" * len(out), bytes(out))]


def main():
    src, dst = sys.argv[1], sys.argv[2]
    names = sys.argv[3:] or ["proportional", "proportional_msg"]
    for n in names:
        if n.startswith("fontscale="):
            PATCHES[n] = fontscale_patch(n.split("=", 1)[1])
        elif n.startswith("textcolour="):
            PATCHES[n] = textcolour_patch(n.split("=", 1)[1])
        elif n.startswith("textgrey="):
            PATCHES[n] = textgrey_patch(n.split("=", 1)[1])
        elif n.startswith("shadowalpha="):
            a = int(n.split("=", 1)[1], 0)
            PATCHES[n] = [(0x43cf27, bytes.fromhex("ba000100002b5610"),
                           b"\xba" + struct.pack("<I", a) + b"\x90\x90\x90")]
        elif n.startswith("halo="):
            r, k = (int(v) for v in n.split("=", 1)[1].split(","))
            PATCHES[n] = halo_patch(r, k)
        elif n.startswith("outlinedrop="):
            PATCHES[n] = []                                   # applied after the others (copies patched code)
        elif n.startswith("gap="):
            g = -(-0x10000 // int(n.split("=", 1)[1]))   # ceil(65536 / N), like the engine's own setter
            PATCHES[n] = [(0x50f6d4, struct.pack("<I", 0x2aaa), struct.pack("<I", g))]
    data = bytearray(open(src, "rb").read())
    for name in names:
        for va, old, new in PATCHES[name]:
            off = va_to_off(data, va)
            cur = bytes(data[off:off + len(old)])
            if cur == new:
                print(f"{name}: already applied at {va:#x}")
                continue
            if cur != old:
                sys.exit(f"{name}: unexpected bytes at {va:#x}: {cur.hex()} (expected {old.hex()})")
            data[off:off + len(new)] = new
            print(f"{name}: patched {va:#x}")
    for name in [n for n in names if n.startswith("outlinedrop=")]:
        arg = name.split("=", 1)[1]
        offsets = HALO if arg == "halo" else [tuple(int(v) for v in arg.split(",")), (0, 0)]
        for va, old, new in outlinedrop_patch(data, offsets):
            off = va_to_off(data, va)
            assert bytes(data[off:off + len(old)]) == old, f"{name}: unexpected bytes at {va:#x}"
            data[off:off + len(new)] = new
        print(f"{name}: {len(offsets)} outline passes via cave {OUTLINE_CAVE:#x}")
    if any(n.startswith(("textgrey=", "textcolour=", "outlinedrop=")) for n in names):
        vs = struct.unpack("<I", data[TEXT_HDR_VSIZE_OFF:TEXT_HDR_VSIZE_OFF + 4])[0]
        if vs == 0xE1CDB:
            data[TEXT_HDR_VSIZE_OFF:TEXT_HDR_VSIZE_OFF + 4] = struct.pack("<I", 0xE1E00)
            print("text section VirtualSize 0xe1cdb -> 0xe1e00")
    open(dst, "wb").write(data)


if __name__ == "__main__":
    main()
