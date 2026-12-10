#!/usr/bin/env python3
"""Bold speaker names. The engine's bold flag has no effect with our font, so names get their own glyphs:
make_reading_font.py --bold-font puts bold A-Z / a-z on the 52 half-width katakana codes (cp932 0xA1..0xD4,
never used by the English patch), and this script rewrites the speaker-name strings to those codes - one byte
per letter, so every string keeps its length (spaces, hyphens and apostrophes stay as they are).

Speaker names are standalone strings in each script's string table (after the compiled code) that exactly
match the SPEAKERS whitelist. Only the string table is
searched (it starts at the first long text string and runs backwards over consecutive printable strings).

Usage: bold_names.py <original Script/CVTD> <script dir to update in place (e.g. engine/Script-x15)>"""
import os
import re
import sys

LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
CODE = {ord(c): 0xA1 + i for i, c in enumerate(LETTERS)}
NAME = re.compile(rb"[A-Z][A-Za-z'\-]*( [A-Z][A-Za-z'\-]*){0,2}")
# Speaker labels only (whitelist): other capitalised strings in the tables are resource names ("Black",
# "White"), chapter titles or story text, which must not change.
SPEAKERS = {n.encode() for n in """
Yuki|Takuji|Zakuro|Hasaki|Ayana|Kimika|Kagami|Tsukasa|Tomosane|Mamiya|Satoko|Megu|Nishimura|Shiroyama|
Numada|Kimura|Iida|Kiyoshi|Yasuko|Riruru|Senagawa|Miu|Kiyokawa|Iinuma|Ayumi|Asumi|Usami|Minakami|Hiroo|
Kotomi|Tomo|Mamiya Hasaki|Minakami Yuki|Male Student|Female Student|Master|Teacher|Everyone|Old Lady|
Asumi's Dad|Asumi's Mom|Male Pedestrian|Female Pedestrian|Employee|Onlookers|God|Believer|Waiter|
Male Waiter|Male Teacher|Female Teacher|Mysterious Person|Elderly Male Teacher|Other School Student|
Lowlifes|Evil Person|Customer A|Customer B|Customer|Web Bot|Web Crawler|Announcement""".replace("\n", "").split("|")}
PRINTABLE = set(range(0x20, 0x7f)) | set(range(0x81, 0xfd)) | {0x0a}


def string_table_start(d):
    m = re.search(rb"(?<=\x00)[\x20-\x7e]{30,}(?=\x00)", d)
    if not m:
        return None
    p = m.start()
    while True:                                   # step back over the previous printable, NUL-terminated string
        q = p - 1                                 # the NUL before p
        r = q
        while r > 0 and d[r - 1] in PRINTABLE:
            r -= 1
        if r == q and r > 0 and d[r - 1] == 0:   # empty string: keep going
            p = r
            continue
        if r == q or d[r - 1] != 0:
            return p
        p = r


def main():
    src, dst = sys.argv[1], sys.argv[2]
    names, files = {}, 0
    for n in sorted(os.listdir(src)):
        path = os.path.join(dst, n) if os.path.exists(os.path.join(dst, n)) else os.path.join(src, n)
        d = bytearray(open(path, "rb").read())
        if not d.startswith(b"BurikoCompiledScriptVer1.00"):
            continue
        start = string_table_start(d)
        if start is None:
            continue
        changed = 0
        for m in re.finditer(rb"(?<=\x00)[^\x00]{1,24}(?=\x00)", bytes(d[start:])):
            s = m.group()
            if s not in SPEAKERS:
                continue
            a = start + m.start()
            d[a:a + len(s)] = bytes(CODE.get(b, b) for b in s)
            names[s] = names.get(s, 0) + 1
            changed += 1
        if changed:
            open(os.path.join(dst, n), "wb").write(d)
            files += 1
    print(f"bold names in {files} scripts: {len(names)} distinct")
    print(", ".join(f"{k.decode()}({v})" for k, v in sorted(names.items(), key=lambda kv: -kv[1])))


if __name__ == "__main__":
    main()
