package com.winlator;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Readers for the BGI engine's own formats, so the app can rebuild its patched files from the player's copy
 * of the game instead of shipping game data: "BURIKO ARC20" archives, "DSC FORMAT 1.00" compression and
 * "CompressedBG___" images (v1 Huffman/average filter, v2 DCT). A straight port of android-port/tools/cbg.py;
 * the results must match it byte for byte (deltas are checked by MD5), so the floating-point steps of the
 * v2 decoder keep Python's exact order of operations. CompressedBG v2 follows GARbro's ImageCBG.cs (morkt, MIT).
 */
public final class BgiCodec {
    private BgiCodec() {}

    /** Raw bytes of one entry of a "BURIKO ARC20" archive, or null if it is not there. */
    public static byte[] arcEntry(File arc, String name) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(arc, "r")) {
            byte[] head = new byte[16];
            f.readFully(head);
            if (!new String(head, 0, 12, StandardCharsets.US_ASCII).equals("BURIKO ARC20")) return null;
            int n = u32(head, 12);
            byte[] table = new byte[n * 128];
            f.readFully(table);
            long base = 16 + (long)n * 128;
            for (int i = 0; i < n; i++) {
                int at = i * 128, len = 0;
                while (len < 96 && table[at + len] != 0) len++;
                if (!new String(table, at, len, StandardCharsets.ISO_8859_1).equals(name)) continue;
                byte[] out = new byte[u32(table, at + 100)];
                f.seek(base + (u32(table, at + 96) & 0xFFFFFFFFL));
                f.readFully(out);
                return out;
            }
        }
        return null;
    }

    /** DSC -> bytes; CompressedBG -> the engine's plain 32-bit bitmap; anything else unchanged. */
    public static byte[] decode(byte[] data) {
        if (startsWith(data, "DSC FORMAT 1.00")) data = dsc(data);
        if (startsWith(data, "CompressedBG___")) return cbg(data);
        return data;
    }

    // ---- helpers ----

    private static boolean startsWith(byte[] d, String magic) {
        if (d.length < magic.length()) return false;
        for (int i = 0; i < magic.length(); i++) if (d[i] != (byte)magic.charAt(i)) return false;
        return true;
    }

    private static int u8(byte[] d, int i) { return d[i] & 0xFF; }
    private static int u16(byte[] d, int i) { return u8(d, i) | u8(d, i + 1) << 8; }
    private static int u32(byte[] d, int i) { return u16(d, i) | u16(d, i + 2) << 16; }

    private static int varintPos;

    private static int varint(byte[] buf, int pos) {
        int v = 0, shift = 0;
        while (true) {
            int c = buf[pos++] & 0xFF;
            v |= (c & 0x7F) << shift;
            shift += 7;
            if ((c & 0x80) == 0) {
                varintPos = pos;
                return v;
            }
        }
    }

    /** CompressedBG key step: returns the new key in the high word of the result's long, byte in the low. */
    private static long cbgKey(long key) {
        long v0 = 20021L * (key & 0xFFFF);
        long v1 = 20021L * (key >>> 16);
        v1 = (346L * key + v1 + (v0 >>> 16)) & 0xFFFFFFFFL;
        long next = ((v1 << 16) + (v0 & 0xFFFF) + 1) & 0xFFFFFFFFL;
        return next << 8 | (v1 & 0xFF);
    }

    // ---- DSC FORMAT 1.00 ----

    public static byte[] dsc(byte[] data) {
        long magic = (long)u16(data, 0) << 16;
        long key = u32(data, 0x10) & 0xFFFFFFFFL;
        int dstSize = u32(data, 0x14), decCount = u32(data, 0x18);
        int[] codes = new int[512];
        int nc = 0;
        for (int i = 0; i < 512; i++) {
            long v0 = 20021L * (key & 0xFFFF);
            long v1 = magic | (key >>> 16);
            v1 = (v1 * 20021L + key * 346L) & 0xFFFFFFFFL;
            v1 = (v1 + (v0 >>> 16)) & 0xFFFF;
            key = ((v1 << 16) + (v0 & 0xFFFF) + 1) & 0xFFFFFFFFL;
            int depth = (u8(data, 0x20 + i) - (int)v1) & 0xFF;
            if (depth != 0) codes[nc++] = (depth << 16) + i;
        }
        java.util.Arrays.sort(codes, 0, nc);
        boolean[] hasChild = new boolean[1024];
        int[] leaf = new int[1024];
        int[][] child = new int[1024][2];
        int[][] idx = new int[2][512];
        int nxt = 1, depthNodes = 1, depth = 0, ci = 0, n = 0;
        while (n < nc) {
            int hi = ci;
            ci ^= 1;
            int existed = 0;
            while (n < nc && (codes[n] >> 16) == depth) {
                int node = idx[hi][existed++];
                hasChild[node] = false;
                leaf[node] = codes[n] & 0x1FF;
                n++;
            }
            int create = depthNodes - existed;
            for (int i = 0; i < create; i++) {
                int node = idx[hi][existed + i];
                hasChild[node] = true;
                for (int j = 0; j < 2; j++) {
                    idx[ci][i * 2 + j] = nxt;
                    child[node][j] = nxt;
                    nxt++;
                }
            }
            depth++;
            depthNodes = create * 2;
        }
        byte[] out = new byte[dstSize];
        long bp = 0x220L * 8;
        int dst = 0;
        for (int k = 0; k < decCount; k++) {
            int node = 0;
            do {
                int bit = (data[(int)(bp >> 3)] >> (7 - (int)(bp & 7))) & 1;
                bp++;
                node = child[node][bit];
            } while (hasChild[node]);
            int code = leaf[node];
            if (code >= 256) {
                int off = 0;
                for (int b = 0; b < 12; b++) {
                    off = (off << 1) | ((data[(int)(bp >> 3)] >> (7 - (int)(bp & 7))) & 1);
                    bp++;
                }
                off += 2;
                int count = (code & 0xFF) + 2;
                for (int c = 0; c < count; c++, dst++) out[dst] = out[dst - off];
            }
            else out[dst++] = (byte)code;
        }
        return out;
    }

    // ---- CompressedBG ----

    /** Huffman tree as parallel arrays; node i is internal when internal[i]. Root is the last node. */
    private static final class Tree {
        final int[] left = new int[1024], right = new int[1024];
        final boolean[] internal = new boolean[1024];
        int size;
    }

    private static Tree huffman(long[] weights, boolean v2) {
        int n0 = weights.length;
        boolean[] valid = new boolean[1024];
        long[] w = new long[1024];
        Tree t = new Tree();
        long root = 0;
        for (int i = 0; i < n0; i++) {
            w[i] = weights[i];
            valid[i] = weights[i] != 0;
            t.left[i] = t.right[i] = -1;
            root += weights[i];
        }
        t.size = n0;
        while (true) {
            long weight = 0;
            int[] ch = {-1, -1};
            for (int i = 0; i < 2; i++) {
                if (!v2) {
                    int best = -1;
                    for (int n = 0; n < t.size; n++) if (valid[n] && (best < 0 || w[n] < w[best])) best = n;
                    if (best < 0) continue;
                    ch[i] = best;
                }
                else {
                    long min = 0xFFFFFFFFL;
                    int n = 0;
                    while (n < t.size) {
                        if (valid[n]) {
                            min = w[n];
                            ch[i] = n;
                            n++;
                            break;
                        }
                        n++;
                    }
                    n = Math.max(n, i + 1);
                    while (n < t.size) {
                        if (valid[n] && w[n] < min) {
                            min = w[n];
                            ch[i] = n;
                        }
                        n++;
                    }
                    if (ch[i] == -1) continue;
                }
                valid[ch[i]] = false;
                weight += w[ch[i]];
            }
            int node = t.size++;
            valid[node] = true;
            t.internal[node] = true;
            w[node] = weight;
            t.left[node] = ch[0];
            t.right[node] = ch[1];
            if (weight >= root) return t;
        }
    }

    private static final class Bits {
        final byte[] buf;
        final int base;
        long bit;

        Bits(byte[] buf, int base, int pos) {
            this.buf = buf;
            this.base = base;
            this.bit = (long)pos * 8;
        }

        int get(int n) {
            int v = 0;
            for (int i = 0; i < n; i++) {
                v = (v << 1) | ((buf[base + (int)(bit >> 3)] >> (7 - (int)(bit & 7))) & 1);
                bit++;
            }
            return v;
        }

        int token(Tree t) {
            int n = t.size - 1;
            while (t.internal[n]) n = get(1) != 0 ? t.right[n] : t.left[n];
            return n;
        }
    }

    private static byte[] plain(int w, int h, byte[] bgra) {
        byte[] out = new byte[16 + bgra.length];
        out[0] = (byte)w;
        out[1] = (byte)(w >> 8);
        out[2] = (byte)h;
        out[3] = (byte)(h >> 8);
        out[4] = 32;
        System.arraycopy(bgra, 0, out, 16, bgra.length);
        return out;
    }

    public static byte[] cbg(byte[] data) {
        int w = u16(data, 0x10), h = u16(data, 0x12), bpp = u32(data, 0x14);
        int interLen = u32(data, 0x20), encLen = u32(data, 0x28);
        long key = u32(data, 0x24) & 0xFFFFFFFFL;
        int version = u16(data, 0x2E);
        byte[] enc = new byte[encLen];
        for (int i = 0; i < encLen; i++) {
            long r = cbgKey(key);
            key = r >>> 8;
            enc[i] = (byte)(data[0x30 + i] - (int)(r & 0xFF));
        }
        if (version == 2) return plain(w, h, cbgV2(data, w, h, enc, encLen));
        if (version > 2) throw new IllegalArgumentException("CompressedBG version > 2");
        if (bpp != 32) throw new IllegalArgumentException("only 32-bit CompressedBG v1 is handled");

        long[] weights = new long[256];
        int pos = 0;
        for (int i = 0; i < 256; i++) {
            weights[i] = varint(enc, pos) & 0xFFFFFFFFL;
            pos = varintPos;
        }
        Tree tree = huffman(weights, false);
        Bits bits = new Bits(data, 0x30 + encLen, 0);
        byte[] inter = new byte[interLen];
        for (int i = 0; i < interLen; i++) inter[i] = (byte)bits.token(tree);

        byte[] out = new byte[w * h * 4];
        int src = 0, dst = 0;
        boolean zero = false;
        while (dst < out.length) {
            int count = varint(inter, src);
            src = varintPos;
            if (!zero) {
                System.arraycopy(inter, src, out, dst, Math.min(count, out.length - dst));
                src += count;
            }
            dst += count;
            zero = !zero;
        }
        int stride = w * 4;
        for (int y = 0; y < h; y++) {
            int line = y * stride;
            for (int x = 0; x < w; x++) {
                int p = line + x * 4;
                for (int c = 0; c < 4; c++) {
                    int avg = 0;
                    if (x > 0) avg += out[p + c - 4] & 0xFF;
                    if (y > 0) avg += out[p + c - stride] & 0xFF;
                    if (x > 0 && y > 0) avg /= 2;
                    if (avg != 0) out[p + c] = (byte)((out[p + c] & 0xFF) + avg);
                }
            }
        }
        return plain(w, h, out);
    }

    private static final double[] DCT_TABLE = {
        1.00000000, 1.38703990, 1.30656302, 1.17587554, 1.00000000, 0.78569496, 0.54119611, 0.27589938,
        1.38703990, 1.92387950, 1.81225491, 1.63098633, 1.38703990, 1.08979023, 0.75066054, 0.38268343,
        1.30656302, 1.81225491, 1.70710683, 1.53635550, 1.30656302, 1.02655995, 0.70710677, 0.36047992,
        1.17587554, 1.63098633, 1.53635550, 1.38268340, 1.17587554, 0.92387950, 0.63637930, 0.32442334,
        1.00000000, 1.38703990, 1.30656302, 1.17587554, 1.00000000, 0.78569496, 0.54119611, 0.27589938,
        0.78569496, 1.08979023, 1.02655995, 0.92387950, 0.78569496, 0.61731654, 0.42521504, 0.21677275,
        0.54119611, 0.75066054, 0.70710677, 0.63637930, 0.54119611, 0.42521504, 0.29289323, 0.14931567,
        0.27589938, 0.38268343, 0.36047992, 0.32442334, 0.27589938, 0.21677275, 0.14931567, 0.07612047};
    private static final int[] FILL = {0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33,
        40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28, 35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44,
        51, 58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63};

    private static int toShort(double f) {
        int a = 0x80 + (((int)f) >> 3);
        return a <= 0 ? 0 : a <= 0xFF ? a : a < 0x180 ? 0xFF : 0;
    }

    private static int toByte(double f) {
        return f >= 255 ? 255 : f <= 0 ? 0 : (int)f;
    }

    private static void idct(double[] dct, int[] data, int src, int[] block) {
        double[][] tmp = new double[8][8];
        for (int i = 0; i < 8; i++) {
            boolean ac = false;
            for (int k = 1; k < 8; k++) if (data[src + 8 * k + i] != 0) { ac = true; break; }
            if (!ac) {
                double t = data[src + i] * dct[i];
                for (int k = 0; k < 8; k++) tmp[k][i] = t;
                continue;
            }
            double v1 = data[src + i] * dct[i], v2 = data[src + 8 + i] * dct[8 + i];
            double v3 = data[src + 16 + i] * dct[16 + i], v4 = data[src + 24 + i] * dct[24 + i];
            double v5 = data[src + 32 + i] * dct[32 + i], v6 = data[src + 40 + i] * dct[40 + i];
            double v7 = data[src + 48 + i] * dct[48 + i], v8 = data[src + 56 + i] * dct[56 + i];
            double v10 = v1 + v5, v11 = v1 - v5, v12 = v3 + v7;
            double v13 = (v3 - v7) * 1.414213562 - v12;
            double n1 = v10 + v12, n7 = v10 - v12, n3 = v11 + v13, n5 = v11 - v13;
            v1 = n1; v7 = n7; v3 = n3; v5 = n5;
            double v14 = v2 + v8, v15 = v2 - v8, v16 = v6 + v4, v17 = v6 - v4;
            v8 = v14 + v16;
            v11 = (v14 - v16) * 1.414213562;
            double v9 = (v17 + v15) * 1.847759065;
            v10 = 1.082392200 * v15 - v9;
            v13 = -2.613125930 * v17 + v9;
            v6 = v13 - v8;
            v4 = v11 - v6;
            v2 = v10 + v4;
            tmp[0][i] = v1 + v8; tmp[1][i] = v3 + v6; tmp[2][i] = v5 + v4; tmp[3][i] = v7 - v2;
            tmp[4][i] = v7 + v2; tmp[5][i] = v5 - v4; tmp[6][i] = v3 - v6; tmp[7][i] = v1 - v8;
        }
        int out = 0;
        for (int i = 0; i < 8; i++) {
            double[] t = tmp[i];
            double v10 = t[0] + t[4], v11 = t[0] - t[4], v12 = t[2] + t[6], v13 = t[2] - t[6];
            double v14 = t[1] + t[7], v15 = t[1] - t[7], v16 = t[5] + t[3], v17 = t[5] - t[3];
            v13 = 1.414213562 * v13 - v12;
            double v1 = v10 + v12, v7 = v10 - v12, v3 = v11 + v13, v5 = v11 - v13;
            double v8 = v14 + v16;
            v11 = (v14 - v16) * 1.414213562;
            double v9 = (v17 + v15) * 1.847759065;
            v10 = v9 - v15 * 1.082392200;
            v13 = v9 - v17 * 2.613125930;
            double v6 = v13 - v8;
            double v4 = v11 - v6;
            double v2 = v10 - v4;
            block[out++] = toShort(v1 + v8);
            block[out++] = toShort(v3 + v6);
            block[out++] = toShort(v5 + v4);
            block[out++] = toShort(v7 + v2);
            block[out++] = toShort(v7 - v2);
            block[out++] = toShort(v5 - v4);
            block[out++] = toShort(v3 - v6);
            block[out++] = toShort(v1 - v8);
        }
    }

    private static byte[] cbgV2(byte[] data, int w, int h, byte[] enc, int encLen) {
        double[][] dct = new double[2][64];
        for (int c = 0; c < 2; c++) for (int i = 0; i < 64; i++) dct[c][i] = (enc[c * 64 + i] & 0xFF) * DCT_TABLE[i];
        int pos = 0x30 + encLen, base = pos;
        long[] w1 = new long[0x10], w2 = new long[0xB0];
        for (int i = 0; i < w1.length; i++) { w1[i] = varint(data, pos) & 0xFFFFFFFFL; pos = varintPos; }
        for (int i = 0; i < w2.length; i++) { w2[i] = varint(data, pos) & 0xFFFFFFFFL; pos = varintPos; }
        Tree t1 = huffman(w1, true), t2 = huffman(w2, true);
        int W = (w + 7) & -8, H = (h + 7) & -8, yb = H / 8;
        int inputBase = pos + (yb + 1) * 4 - base;
        int[] offs = new int[yb + 1];
        for (int i = 0; i <= yb; i++) offs[i] = u32(data, pos + 4 * i) - inputBase;
        int inp = pos + (yb + 1) * 4, inpLen = data.length - inp;
        int padSkip = ((W >> 3) + 7) >> 3;
        byte[] out = new byte[W * H * 4];
        int[][] blk = new int[3][64];
        for (int row = 0; row < yb; row++) {
            int start = offs[row] + padSkip;
            int end = row + 1 == yb ? inpLen : offs[row + 1];
            int size = varint(data, inp + start);
            Bits bits = new Bits(data, inp, varintPos - inp);
            int[] cd = new int[size];
            int acc = 0;
            for (int i = 0; i < size; i += 64) {
                int c = bits.token(t1);
                if (c != 0) {
                    int v = bits.get(c);
                    if ((v >> (c - 1)) == 0) v = ((-1 << c) | v) + 1;
                    acc += v;
                }
                cd[i] = acc;
            }
            bits.bit = (bits.bit + 7) & ~7L;
            for (int i = 0; i < size; i += 64) {
                int idx = 1;
                while (idx < 64 && (bits.bit >> 3) < end) {
                    int code = bits.token(t2);
                    if (code == 0) break;
                    if (code == 0xF) {
                        idx += 0x10;
                        continue;
                    }
                    idx += code & 0xF;
                    if (idx >= 64) break;
                    code >>= 4;
                    int v = bits.get(code);
                    if (code != 0 && (v >> (code - 1)) == 0) v = ((-1 << code) | v) + 1;
                    cd[i + FILL[idx]] = v;
                    idx++;
                }
            }
            int dst = row * W * 32;
            for (int b = 0; b < W / 8; b++) {
                int src = b * 64;
                for (int ch = 0; ch < 3; ch++) {
                    idct(dct[ch != 0 ? 1 : 0], cd, src, blk[ch]);
                    src += W * 8;
                }
                for (int j = 0; j < 64; j++) {
                    int cy = blk[0][j], cb = blk[1][j], cr = blk[2][j];
                    double r = cy + 1.402 * cr - 178.956;
                    double g = cy - 0.34414 * cb - 0.71414 * cr + 135.95984;
                    double bl = cy + 1.772 * cb - 226.316;
                    int q = dst + ((j >> 3) * W + (j & 7)) * 4;
                    out[q] = (byte)toByte(bl);
                    out[q + 1] = (byte)toByte(g);
                    out[q + 2] = (byte)toByte(r);
                    out[q + 3] = (byte)255;
                }
                dst += 32;
            }
        }
        byte[] res = new byte[w * h * 4];
        for (int y = 0; y < h; y++) System.arraycopy(out, y * W * 4, res, y * w * 4, w * 4);
        return res;
    }
}
