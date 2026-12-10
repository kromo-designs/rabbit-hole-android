#!/usr/bin/env python3
"""Build "SubahibiGothic", the font the game uses in place of MS Gothic, tuned for phone screens.

Japanese glyphs: Noto Sans Mono CJK JP Bold (SIL OFL 1.1), on MS Gothic's full-width grid.
English glyphs:  Roboto (SIL OFL 1.1, variable font), instanced at a chosen weight, keeping its own
                 proportional letter widths for a modern visual-novel look. Without --latin-font the
                 Noto half-width Latin is kept instead (optionally widened/flattened).

Steps:
  1. Subset Noto to every character representable in Shift-JIS (cp932) plus ASCII; drop OpenType
     layout tables so no kerning/proportional features run.
  2. Scale CJK glyphs by --scale around the centre of their cell (advance widths unchanged).
  3. Replace single-byte characters (ASCII, Latin-1) with the Latin font's glyphs and widths.
  4. Copy IPAGothic's vertical metrics (win/hhea ascent+descent), because BGI asks for fonts by cell
     height; Noto's taller metrics would otherwise render everything ~30% smaller.
  5. Rename the family to "SubahibiGothic" (weight Regular, so Wine never adds synthetic bold).

Current build (proportional English, used with the BGI.exe proportional patches):
  make_reading_font.py fonts-src/NotoSansMonoCJKjp-Bold.otf SubahibiGothic.otf \
        --latin-font fonts-src/Roboto-Regular.ttf --latin-weight 500 --latin-scale 1.15

Usage:
  make_reading_font.py NotoSansMonoCJKjp-Bold.otf out.otf [--scale 1.15]
        [--latin-font Roboto.ttf --latin-weight 500 --latin-scale 1.15]
        [--latin-widen 1.4 --latin-height 0.95]      (only without --latin-font)
"""
import argparse

from fontTools import subset
from fontTools.pens.t2CharStringPen import T2CharStringPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

FAMILY = "SubahibiGothic"
# IPAGothic metrics expressed per 1000 units/em (1802/2048, 401/2048): what the game renders with today.
ASCENT, DESCENT = 880, 196
SINGLE_BYTE = list(range(0x20, 0x7F)) + list(range(0xA0, 0x100)) + list(range(0xFF61, 0xFFA0))   # + half-width katakana


def cp932_codepoints():
    cps = set(range(0x20, 0x7F))
    for cp in range(0x80, 0x10000):
        if 0xD800 <= cp <= 0xDFFF:
            continue
        try:
            chr(cp).encode("cp932")
            cps.add(cp)
        except UnicodeEncodeError:
            pass
    return cps


def load_latin(path, weight):
    font = TTFont(path)
    if "fvar" in font:
        from fontTools.varLib import instancer
        axes = {a.axisTag: a.defaultValue for a in font["fvar"].axes}
        axes["wght"] = weight
        if "ital" in axes:
            axes["ital"] = 0
        if "wdth" in axes:
            axes["wdth"] = 100
        font = instancer.instantiateVariableFont(font, axes)
    return font


def redraw(charstrings, glyphset, name, advance, matrix, src_glyphset=None, src_name=None):
    cs, _ = charstrings.getItemAndSelector(name)
    private = cs.private
    width_arg = None if advance == private.defaultWidthX else advance - private.nominalWidthX
    pen = T2CharStringPen(width_arg, src_glyphset or glyphset)  # components resolve in the source font
    (src_glyphset or glyphset)[src_name or name].draw(TransformPen(pen, matrix))
    charstrings[name].program = pen.getCharString(private=private, globalSubrs=cs.globalSubrs).program


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("dst")
    ap.add_argument("--scale", type=float, default=1.15)
    ap.add_argument("--latin-font")
    ap.add_argument("--latin-weight", type=float, default=600)
    ap.add_argument("--latin-scale", type=float, default=1.15)
    ap.add_argument("--latin-mono", action="store_true",
                    help="monospaced Latin font: keep the half-width cell and centre each glyph in it")
    ap.add_argument("--bold-font", help="bold Latin font drawn on the half-width katakana codes U+FF61.. "
                    "(A-Z then a-z), used for speaker names (tools/bold_names.py)")
    ap.add_argument("--latin-widen", type=float, default=1.0)
    ap.add_argument("--latin-height", type=float, default=1.0)
    args = ap.parse_args()

    font = TTFont(args.src)
    opts = subset.Options()
    opts.layout_features = []
    opts.drop_tables += ["GSUB", "GPOS", "GDEF", "BASE", "VORG", "vhea", "vmtx", "DSIG"]
    opts.desubroutinize = True
    opts.hinting = False
    opts.name_IDs = ["*"]
    opts.notdef_outline = True
    sub = subset.Subsetter(opts)
    sub.populate(unicodes=cp932_codepoints())
    sub.subset(font)

    cff = font["CFF "].cff
    top = cff[cff.fontNames[0]]
    charstrings = top.CharStrings
    hmtx = font["hmtx"]
    glyphset = font.getGlyphSet()
    cmap = font.getBestCmap()
    single = {cmap[cp]: cp for cp in SINGLE_BYTE if cp in cmap}
    centre_y = (880 - 120) / 2.0  # middle of the CJK em box

    latin = latin_cmap = latin_gs = None
    if args.latin_font:
        latin = load_latin(args.latin_font, args.latin_weight)
        latin_cmap = latin.getBestCmap()
        latin_gs = latin.getGlyphSet()
        latin_k = 1000.0 / latin["head"].unitsPerEm * args.latin_scale

    bold = bold_cmap = bold_gs = None
    letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    bold_cp = {0xFF61 + i: ord(c) for i, c in enumerate(letters)}
    if args.bold_font:
        bold = TTFont(args.bold_font)
        bold_cmap, bold_gs = bold.getBestCmap(), bold.getGlyphSet()
        bold_k = 1000.0 / bold["head"].unitsPerEm * args.latin_scale

    for name in font.getGlyphOrder():
        advance = hmtx[name][0]
        cp = single.get(name)
        if cp in bold_cp and bold is not None:
            src = bold_cmap[bold_cp[cp]]
            new_adv = int(round(bold["hmtx"][src][0] * bold_k))
            hmtx[name] = (new_adv, int(round(bold["hmtx"][src][1] * bold_k)))
            redraw(charstrings, glyphset, name, new_adv, (bold_k, 0, 0, bold_k, 0, 0), bold_gs, src)
        elif cp is not None and latin is not None and cp in latin_cmap and args.latin_mono:
            # BGI places every single-byte character on a fixed pitch, so centre the glyph on the cell.
            src = latin_cmap[cp]
            src_adv = latin["hmtx"][src][0]
            dx = advance / 2.0 - latin_k * src_adv / 2.0
            redraw(charstrings, glyphset, name, advance, (latin_k, 0, 0, latin_k, dx, 0), latin_gs, src)
        elif cp is not None and latin is not None and cp in latin_cmap:
            src = latin_cmap[cp]
            new_adv = int(round(latin["hmtx"][src][0] * latin_k))
            hmtx[name] = (new_adv, int(round(latin["hmtx"][src][1] * latin_k)))
            redraw(charstrings, glyphset, name, new_adv, (latin_k, 0, 0, latin_k, 0, 0), latin_gs, src)
        elif cp is not None:
            cx = advance / 2.0
            sx, sy = args.scale * args.latin_widen, args.scale * args.latin_height
            redraw(charstrings, glyphset, name, advance, (sx, 0, 0, sy, cx - sx * cx, 0))
        else:
            cx = advance / 2.0
            s = args.scale
            redraw(charstrings, glyphset, name, advance, (s, 0, 0, s, cx - s * cx, centre_y - s * centre_y))

    os2, hhea = font["OS/2"], font["hhea"]
    os2.usWinAscent, os2.usWinDescent = ASCENT, DESCENT
    os2.sTypoAscender, os2.sTypoDescender, os2.sTypoLineGap = ASCENT, -DESCENT, 0
    hhea.ascent, hhea.descent, hhea.lineGap = ASCENT, -DESCENT, 0
    # BGI creates its fonts with a fixed width of half the height (CreateFontA nWidth), and GDI/Wine scale
    # glyphs horizontally by nWidth / xAvgCharWidth. MS Gothic reports half an em, so we must too;
    # Noto's CJK-weighted average (~0.98 em) made every glyph render at about half its width.
    os2.xAvgCharWidth = 500
    os2.usWeightClass = 400
    os2.fsSelection = (os2.fsSelection & ~0b100001) | 0b1000000  # clear BOLD/ITALIC, set REGULAR
    font["head"].macStyle = 0
    if latin is not None and not args.latin_mono:
        os2.panose.bProportion = 0  # no longer monospaced
        font["post"].isFixedPitch = 0
        top.isFixedPitch = 0

    name_table = font["name"]
    for rec in list(name_table.names):
        if rec.nameID in (1, 4, 16, 21):
            name_table.setName(FAMILY, rec.nameID, rec.platformID, rec.platEncID, rec.langID)
        elif rec.nameID in (2, 17, 22):
            name_table.setName("Regular", rec.nameID, rec.platformID, rec.platEncID, rec.langID)
        elif rec.nameID == 6:
            name_table.setName(FAMILY + "-Regular", rec.nameID, rec.platformID, rec.platEncID, rec.langID)
        elif rec.nameID == 3:
            name_table.setName(FAMILY + ";" + str(args), rec.nameID, rec.platformID, rec.platEncID, rec.langID)
    top.FullName = FAMILY
    top.FamilyName = FAMILY
    top.Weight = "Regular"
    cff.fontNames[0] = FAMILY + "-Regular"

    font.save(args.dst)
    print(f"wrote {args.dst}: {len(font.getGlyphOrder())} glyphs; cjk x{args.scale}; latin "
          + (f"{args.latin_font} wght {args.latin_weight} x{args.latin_scale}" if latin else f"noto x{args.latin_widen}/{args.latin_height}"))


if __name__ == "__main__":
    main()
