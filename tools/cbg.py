#!/usr/bin/env python3
"""BGI images: decode 'CompressedBG___' (version 1), write the engine's plain uncompressed format, export PNG.

CompressedBG v1 layout (after the 16-byte magic):
  u16 width, u16 height, u32 bpp, 8 reserved, u32 intermediate length, u32 key, u32 encoded length,
  u8 checksum, u8 check-xor, u16 version.
  The encoded block is a weight table (256 varints) obfuscated with an LCG keyed by `key`; it builds a
  Huffman tree that decodes `intermediate length` bytes; those are zero-run packed (alternating copy/zero
  varint counts); finally pixels are delta-coded against the average of the left and upper neighbours.

Plain format accepted by the engine: u16 width, u16 height, u16 bpp (32), 10 zero bytes, then BGRA rows.

Usage:
  cbg.py topng <in> <out.png>
  cbg.py info <in>
"""
import struct
import sys
import zlib


def _update_key(key):
    v0 = 20021 * (key & 0xFFFF)
    v1 = 20021 * (key >> 16)
    v1 = (346 * key + v1 + (v0 >> 16)) & 0xFFFFFFFF
    key = ((v1 << 16) + (v0 & 0xFFFF) + 1) & 0xFFFFFFFF
    return key, v1 & 0xFF


def _varint(buf, pos):
    v = shift = 0
    while True:
        c = buf[pos]
        pos += 1
        v |= (c & 0x7F) << shift
        shift += 7
        if not c & 0x80:
            return v, pos


def _huffman(weights):
    nodes = [[w != 0, False, w, -1, -1] for w in weights]   # valid, parent, weight, left, right
    root_weight = sum(weights)
    while True:
        weight = 0
        child = [-1, -1]
        for i in range(2):
            best = None
            for n, node in enumerate(nodes):
                if node[0] and (best is None or node[2] < nodes[best][2]):
                    best = n
            if best is None:
                continue
            child[i] = best
            nodes[best][0] = False
            weight += nodes[best][2]
        nodes.append([True, True, weight, child[0], child[1]])
        if weight >= root_weight:
            return nodes


# ---- CompressedBG version 2 (DCT): ported from GARbro's ImageCBG.cs (c) morkt, MIT licence ----
_DCT_TABLE = [
    1.00000000, 1.38703990, 1.30656302, 1.17587554, 1.00000000, 0.78569496, 0.54119611, 0.27589938,
    1.38703990, 1.92387950, 1.81225491, 1.63098633, 1.38703990, 1.08979023, 0.75066054, 0.38268343,
    1.30656302, 1.81225491, 1.70710683, 1.53635550, 1.30656302, 1.02655995, 0.70710677, 0.36047992,
    1.17587554, 1.63098633, 1.53635550, 1.38268340, 1.17587554, 0.92387950, 0.63637930, 0.32442334,
    1.00000000, 1.38703990, 1.30656302, 1.17587554, 1.00000000, 0.78569496, 0.54119611, 0.27589938,
    0.78569496, 1.08979023, 1.02655995, 0.92387950, 0.78569496, 0.61731654, 0.42521504, 0.21677275,
    0.54119611, 0.75066054, 0.70710677, 0.63637930, 0.54119611, 0.42521504, 0.29289323, 0.14931567,
    0.27589938, 0.38268343, 0.36047992, 0.32442334, 0.27589938, 0.21677275, 0.14931567, 0.07612047]
_FILL = [0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13,
         6, 7, 14, 21, 28, 35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45, 38,
         31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63]


def _huffman_v2(weights):
    nodes = [[w != 0, False, w, -1, -1] for w in weights]
    root_weight = sum(weights)
    while True:
        weight, child = 0, [-1, -1]
        for i in range(2):
            min_w, n = 0xFFFFFFFF, 0
            while n < len(nodes):
                if nodes[n][0]:
                    min_w = nodes[n][2]
                    child[i] = n
                    n += 1
                    break
                n += 1
            n = max(n, i + 1)
            while n < len(nodes):
                if nodes[n][0] and nodes[n][2] < min_w:
                    min_w, child[i] = nodes[n][2], n
                n += 1
            if child[i] == -1:
                continue
            nodes[child[i]][0] = False
            weight += nodes[child[i]][2]
        nodes.append([True, True, weight, child[0], child[1]])
        if weight >= root_weight:
            return nodes


class _Bits:
    def __init__(self, buf, pos):
        self.buf, self.bit = buf, pos * 8

    def get(self, n):
        v = 0
        for _ in range(n):
            v = (v << 1) | ((self.buf[self.bit >> 3] >> (7 - (self.bit & 7))) & 1)
            self.bit += 1
        return v

    def token(self, tree):
        n = len(tree) - 1
        while tree[n][1]:
            n = tree[n][4] if self.get(1) else tree[n][3]
        return n


def _short(f):
    a = 0x80 + (int(f) >> 3)
    return 0 if a <= 0 else a if a <= 0xFF else 0xFF if a < 0x180 else 0


def _idct(dct, data, src, block):
    tmp = [[0.0] * 8 for _ in range(8)]
    for i in range(8):
        col = [data[src + 8 * k + i] for k in range(8)]
        if not any(col[1:]):
            t = col[0] * dct[i]
            for k in range(8):
                tmp[k][i] = t
            continue
        v1, v2, v3, v4, v5, v6, v7, v8 = (col[k] * dct[8 * k + i] for k in range(8))
        v10, v11, v12 = v1 + v5, v1 - v5, v3 + v7
        v13 = (v3 - v7) * 1.414213562 - v12
        v1, v7, v3, v5 = v10 + v12, v10 - v12, v11 + v13, v11 - v13
        v14, v15, v16, v17 = v2 + v8, v2 - v8, v6 + v4, v6 - v4
        v8 = v14 + v16
        v11 = (v14 - v16) * 1.414213562
        v9 = (v17 + v15) * 1.847759065
        v10 = 1.082392200 * v15 - v9
        v13 = -2.613125930 * v17 + v9
        v6 = v13 - v8
        v4 = v11 - v6
        v2 = v10 + v4
        tmp[0][i], tmp[1][i], tmp[2][i], tmp[3][i] = v1 + v8, v3 + v6, v5 + v4, v7 - v2
        tmp[4][i], tmp[5][i], tmp[6][i], tmp[7][i] = v7 + v2, v5 - v4, v3 - v6, v1 - v8
    out = 0
    for i in range(8):
        t = tmp[i]
        v10, v11, v12, v13 = t[0] + t[4], t[0] - t[4], t[2] + t[6], t[2] - t[6]
        v14, v15, v16, v17 = t[1] + t[7], t[1] - t[7], t[5] + t[3], t[5] - t[3]
        v13 = 1.414213562 * v13 - v12
        v1, v7, v3, v5 = v10 + v12, v10 - v12, v11 + v13, v11 - v13
        v8 = v14 + v16
        v11 = (v14 - v16) * 1.414213562
        v9 = (v17 + v15) * 1.847759065
        v10 = v9 - v15 * 1.082392200
        v13 = v9 - v17 * 2.613125930
        v6 = v13 - v8
        v4 = v11 - v6
        v2 = v10 - v4
        for val in (v1 + v8, v3 + v6, v5 + v4, v7 + v2, v7 - v2, v5 - v4, v3 - v6, v1 - v8):
            block[out] = _short(val)
            out += 1


def _byte(f):
    return 255 if f >= 255 else 0 if f <= 0 else int(f)


def decode_v2(data, w, h, bpp, key, enc_len):
    enc = bytearray(data[0x30:0x30 + enc_len])
    for i in range(enc_len):
        key, k = _update_key(key)
        enc[i] = (enc[i] - k) & 0xFF
    dct = [[enc[c * 64 + i] * _DCT_TABLE[i] for i in range(64)] for c in range(2)]
    pos = 0x30 + enc_len
    base = pos
    w1 = []
    for _ in range(0x10):
        v, pos = _varint(data, pos); w1.append(v)
    w2 = []
    for _ in range(0xB0):
        v, pos = _varint(data, pos); w2.append(v)
    t1, t2 = _huffman_v2(w1), _huffman_v2(w2)
    W, H = (w + 7) & -8, (h + 7) & -8
    yb = H // 8
    input_base = pos + (yb + 1) * 4 - base
    offs = [struct.unpack_from("<i", data, pos + 4 * i)[0] - input_base for i in range(yb + 1)]
    inp = data[pos + (yb + 1) * 4:]
    pad_skip = ((W >> 3) + 7) >> 3
    out = bytearray(W * H * 4)
    blk = [[0] * 64 for _ in range(3)]
    for row in range(yb):
        start = offs[row] + pad_skip
        end = len(inp) if row + 1 == yb else offs[row + 1]
        size, p = _varint(inp, start)
        bits = _Bits(inp, p)
        cd = [0] * size
        acc = 0
        for i in range(0, size, 64):
            c = bits.token(t1)
            if c:
                v = bits.get(c)
                if not v >> (c - 1):
                    v = (-1 << c | v) + 1
                acc += v
            cd[i] = acc
        bits.bit = (bits.bit + 7) & ~7
        for i in range(0, size, 64):
            idx = 1
            while idx < 64 and (bits.bit >> 3) < end:
                code = bits.token(t2)
                if code == 0:
                    break
                if code == 0xF:
                    idx += 0x10
                    continue
                idx += code & 0xF
                if idx >= 64:
                    break
                code >>= 4
                v = bits.get(code)
                if code and not v >> (code - 1):
                    v = (-1 << code | v) + 1
                cd[i + _FILL[idx]] = v
                idx += 1
        dst = row * W * 32
        for b in range(W // 8):
            src = b * 64
            for ch in range(3):
                _idct(dct[1 if ch else 0], cd, src, blk[ch])
                src += W * 8
            for j in range(64):
                cy, cb, cr = blk[0][j], blk[1][j], blk[2][j]
                r = cy + 1.402 * cr - 178.956
                g = cy - 0.34414 * cb - 0.71414 * cr + 135.95984
                bl = cy + 1.772 * cb - 226.316
                q = dst + ((j >> 3) * W + (j & 7)) * 4
                out[q], out[q + 1], out[q + 2], out[q + 3] = _byte(bl), _byte(g), _byte(r), 255
            dst += 32
    # crop the 8-aligned buffer to w x h (BGRA)
    res = bytearray(w * h * 4)
    for y in range(h):
        res[y * w * 4:(y + 1) * w * 4] = out[y * W * 4:y * W * 4 + w * 4]
    return w, h, 32, bytes(res)


def decode(data):
    if not data.startswith(b"CompressedBG___"):
        raise ValueError("not a CompressedBG image")
    w, h, bpp = struct.unpack_from("<HHI", data, 0x10)
    inter_len, key, enc_len = struct.unpack_from("<III", data, 0x20)
    check_sum, check_xor, version = struct.unpack_from("<BBH", data, 0x2C)
    if version == 2:
        return decode_v2(data, w, h, bpp, key, enc_len)
    if version > 2:
        raise ValueError("CompressedBG version > 2 not supported")
    enc = bytearray(data[0x30:0x30 + enc_len])
    s = x = 0
    for i in range(enc_len):
        key, k = _update_key(key)
        enc[i] = (enc[i] - k) & 0xFF
        s = (s + enc[i]) & 0xFF
        x ^= enc[i]
    if s != check_sum or x != check_xor:
        raise ValueError("checksum mismatch")
    weights, pos = [], 0
    for _ in range(256):
        v, pos = _varint(enc, pos)
        weights.append(v)
    tree = _huffman(weights)
    root = len(tree) - 1

    bits = data[0x30 + enc_len:]
    inter = bytearray(inter_len)
    bitpos = 0
    for i in range(inter_len):
        n = root
        while tree[n][1]:
            bit = (bits[bitpos >> 3] >> (7 - (bitpos & 7))) & 1
            bitpos += 1
            n = tree[n][4] if bit else tree[n][3]
        inter[i] = n

    pixel = bpp // 8
    out = bytearray(w * h * pixel)
    src = dst = 0
    zero = False
    while dst < len(out):
        count, src = _varint(inter, src)
        if not zero:
            out[dst:dst + count] = inter[src:src + count]
            src += count
        dst += count
        zero = not zero

    stride = w * pixel
    for y in range(h):
        line = y * stride
        for xx in range(w):
            p = line + xx * pixel
            for c in range(pixel):
                avg = 0
                if xx > 0:
                    avg += out[p + c - pixel]
                if y > 0:
                    avg += out[p + c - stride]
                if xx > 0 and y > 0:
                    avg //= 2
                if avg:
                    out[p + c] = (out[p + c] + avg) & 0xFF
    return w, h, bpp, bytes(out)


def dsc_decode(data):
    """BGI 'DSC FORMAT 1.00' container (LZ77 + Huffman, code lengths obfuscated with an LCG)."""
    magic = struct.unpack_from("<H", data, 0)[0] << 16
    key, dst_size, dec_count = struct.unpack_from("<III", data, 0x10)

    def upd():
        nonlocal key
        v0 = 20021 * (key & 0xFFFF)
        v1 = magic | (key >> 16)
        v1 = (v1 * 20021 + key * 346) & 0xFFFFFFFF
        v1 = (v1 + (v0 >> 16)) & 0xFFFF
        key = ((v1 << 16) + (v0 & 0xFFFF) + 1) & 0xFFFFFFFF
        return v1

    codes = []
    for i in range(512):
        depth = (data[0x20 + i] - upd()) & 0xFF
        if depth:
            codes.append((depth << 16) + i)
    codes.sort()
    # canonical tree build, as in the engine
    has_child, leaf, child = [False] * 1024, [0] * 1024, [[0, 0] for _ in range(1024)]
    idx = [[0] * 512, [0] * 512]
    nxt, depth_nodes, depth, ci, n = 1, 1, 0, 0, 0
    while n < len(codes):
        hi = ci
        ci ^= 1
        existed = 0
        while n < len(codes) and (codes[n] >> 16) == depth:
            node = idx[hi][existed]
            existed += 1
            has_child[node] = False
            leaf[node] = codes[n] & 0x1FF
            n += 1
        create = depth_nodes - existed
        for i in range(create):
            node = idx[hi][existed + i]
            has_child[node] = True
            for j in range(2):
                idx[ci][i * 2 + j] = nxt
                child[node][j] = nxt
                nxt += 1
        depth += 1
        depth_nodes = create * 2
    bits = data[0x220:]
    bp = 0

    def bit():
        nonlocal bp
        b = (bits[bp >> 3] >> (7 - (bp & 7))) & 1
        bp += 1
        return b
    out = bytearray(dst_size)
    dst = 0
    for _ in range(dec_count):
        node = 0
        while True:
            node = child[node][bit()]
            if not has_child[node]:
                break
        code = leaf[node]
        if code >= 256:
            off = 0
            for _ in range(12):
                off = (off << 1) | bit()
            off += 2
            count = (code & 0xFF) + 2
            for _ in range(count):
                out[dst] = out[dst - off]
                dst += 1
        else:
            out[dst] = code
            dst += 1
    return bytes(out)


def read(path):
    data = open(path, "rb").read()
    if data.startswith(b"DSC FORMAT 1.00"):
        data = dsc_decode(data)
    if data.startswith(b"CompressedBG___"):
        return decode(data)
    w, h, bpp = struct.unpack_from("<HHH", data, 0)
    return w, h, bpp, data[16:16 + w * h * (bpp // 8)]


def arc_entry(arc_path, name):
    """Raw bytes of one entry in a 'BURIKO ARC20' archive."""
    d = open(arc_path, "rb").read()
    if not d.startswith(b"BURIKO ARC20"):
        raise ValueError("not an ARC20 archive")
    n = struct.unpack_from("<I", d, 12)[0]
    base = 16 + n * 128
    for i in range(n):
        e = d[16 + i * 128:16 + i * 128 + 128]
        if e[:96].split(b"\0")[0].decode("cp932") == name:
            off, size = struct.unpack_from("<II", e, 96)
            return d[base + off:base + off + size]
    raise KeyError(name)


def decode_any(data):
    if data.startswith(b"DSC FORMAT 1.00"):
        data = dsc_decode(data)
    if data.startswith(b"CompressedBG___"):
        return decode(data)
    w, h, bpp = struct.unpack_from("<HHH", data, 0)
    return w, h, bpp, data[16:16 + w * h * (bpp // 8)]


def write_plain(path, w, h, bgra):
    open(path, "wb").write(struct.pack("<HHH", w, h, 32) + b"\0" * 10 + bytes(bgra))


def write_png(path, w, h, bgra):
    raw = bytearray()
    for y in range(h):
        raw.append(0)
        row = bgra[y * w * 4:(y + 1) * w * 4]
        for i in range(0, len(row), 4):
            raw += bytes((row[i + 2], row[i + 1], row[i], row[i + 3]))

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b"")
    open(path, "wb").write(png)


if __name__ == "__main__":
    cmd = sys.argv[1]
    w, h, bpp, px = read(sys.argv[2])
    if cmd == "info":
        print(f"{w}x{h} {bpp}bpp")
    elif cmd == "topng":
        write_png(sys.argv[3], w, h, px)
        print(f"{w}x{h} -> {sys.argv[3]}")
