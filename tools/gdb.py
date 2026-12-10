#!/usr/bin/env python3
"""BGI global save data (BGI.gdb): 'SDC FORMAT 1.00' container, reverse-engineered from BGI.exe (0x49c780 decode,
0x49c810 encrypt, 0x49c990 save).

Header (32 bytes): magic(16) | key u32 | packed size u32 | unpacked size u32 | sum16 | xor16, where sum16/xor16 are
the low words of the sum and xor of the encrypted body bytes. Body: each byte = packed byte + keystream byte (the
same LCG as DSC archives). Packed stream: control byte c < 0x80 -> copy c+1 literal bytes; c >= 0x80 -> copy
((c >> 3) & 15) + 2 bytes from ((c & 7) << 8 | next byte) + 2 bytes back."""
import struct

MAGIC = b"SDC FORMAT 1.00\0"


def _keystream(key, n):
    out = bytearray(n)
    for i in range(n):
        v0 = 20021 * (key & 0xFFFF)
        v1 = ((key >> 16) * 20021 + key * 346) & 0xFFFFFFFF
        v1 = (v1 + (v0 >> 16)) & 0xFFFF
        key = ((v1 << 16) + (v0 & 0xFFFF) + 1) & 0xFFFFFFFF
        out[i] = v1 & 0xFF
    return out


def decode(data):
    assert data[:16] == MAGIC, "not an SDC file"
    key, packed, size = struct.unpack_from("<III", data, 16)
    ks = _keystream(key, packed)
    p = bytes((b - k) & 0xFF for b, k in zip(data[32:32 + packed], ks))
    out, i = bytearray(), 0
    while i < len(p):
        c = p[i]
        if c < 0x80:
            out += p[i + 1:i + 2 + c]
            i += c + 2
        else:
            n, dist = ((c >> 3) & 15) + 2, ((c & 7) << 8 | p[i + 1]) + 2
            for _ in range(n):
                out.append(out[-dist])
            i += 2
    assert len(out) == size, (len(out), size)
    return key, bytes(out)


def _pack(raw):
    """Greedy LZ for the format above (window 2049, match 2..17)."""
    out, lit, i, n = bytearray(), bytearray(), 0, len(raw)

    def flush():
        nonlocal lit
        for j in range(0, len(lit), 128):
            chunk = lit[j:j + 128]
            out.append(len(chunk) - 1)
            out.extend(chunk)
        lit = bytearray()
    while i < n:
        best_len, best_dist = 0, 0
        for dist in range(2, min(2049, i) + 1):
            l = 0
            while l < 17 and i + l < n and raw[i + l] == raw[i + l - dist]:
                l += 1
            if l > best_len:
                best_len, best_dist = l, dist
                if l == 17:
                    break
        if best_len >= 2:
            flush()
            d = best_dist - 2
            out.append(0x80 | ((best_len - 2) << 3) | (d >> 8))
            out.append(d & 0xFF)
            i += best_len
        else:
            lit.append(raw[i])
            i += 1
    flush()
    return bytes(out)


def encode(raw, key):
    p = _pack(raw)
    ks = _keystream(key, len(p))
    body = bytes((b + k) & 0xFF for b, k in zip(p, ks))
    s, x = sum(body) & 0xFFFF, 0
    for b in body:
        x ^= b
    return MAGIC + struct.pack("<IIIHH", key, len(p), len(raw), s, x) + body
