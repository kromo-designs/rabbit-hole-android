#!/usr/bin/env python3
"""Draw a new dialogue box image (1280x332, the engine's message layer) in a dark style:
rounded panel, transparency easing towards the edges, a faint border, and a halftone dot band in the
lower half whose dots grow towards the bottom. Writes the engine's plain BGRA format (+ optional PNG).

Usage: make_msgbox.py <out> [preview.png]
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import cbg  # noqa: E402

W, H = 1280, 332
MARGIN, RADIUS = 6, 16
BASE = (20, 20, 20)            # panel colour (R, G, B) - neutral, no tint
DOT = (60, 60, 60)             # halftone dot colour
BORDER = (96, 96, 96)
ALPHA_CENTRE, ALPHA_EDGE = 250, 255   # near-solid overall; slightly see-through in the middle, solid edges
FEATHER_COLOUR, FEATHER_OPACITY = (0, 0, 0), 0.85   # black feather: a deeper, more solid silhouette
HALF_TOP, SPACING, DOT_MAX = 0.50, 21.0, 10.5
FADE_X, FADE_TOP, FADE_BOTTOM = 0.11, 0.30, 0.12   # edge fade widths (fraction of width / height)


def smooth(e0, e1, x):
    t = max(0.0, min(1.0, (x - e0) / (e1 - e0)))
    return t * t * (3 - 2 * t)


def rounded_rect_sdf(x, y):
    """Signed distance to the rounded panel edge (negative inside)."""
    cx, cy = W / 2, H / 2
    hx, hy = W / 2 - MARGIN - RADIUS, H / 2 - MARGIN - RADIUS
    qx, qy = abs(x - cx) - hx, abs(y - cy) - hy
    outside = math.hypot(max(qx, 0), max(qy, 0))
    return outside + min(max(qx, qy), 0) - RADIUS


def dot_coverage(x, y):
    """Halftone: staggered grid, radius grows with depth into the lower band, fades near the sides."""
    top = H * HALF_TOP
    if y < top - SPACING:
        return 0.0
    row = round((y - top) / SPACING)
    cy = top + row * SPACING
    offset = (SPACING / 2) if row % 2 else 0.0
    col = round((x - offset) / SPACING)
    cx = col * SPACING + offset
    depth = (cy - top) / (H - MARGIN - top)               # 0 at band top, 1 at bottom
    r = 1.2 + (DOT_MAX - 1.2) * smooth(0.0, 1.0, depth)
    side = min(cx, W - cx) / (W * 0.08)                     # fade the last ~8% at each side
    r *= smooth(0.0, 1.0, side)
    if r <= 0.3:
        return 0.0
    d = math.hypot(x - cx, y - cy)
    return max(0.0, min(1.0, r + 0.5 - d))                 # 1px antialiased edge


def feather_mask():
    """Procedural feather silhouette: a curved shaft (quadratic Bezier) with left/right vane edges that
    swell through the middle and taper to a soft point; filled with 4x vertical supersampling, then textured
    with fine barb streaks, a few natural splits and a wispy base. Returns coverage 0..1 per pixel."""
    import random
    rnd = random.Random(11)
    p0, p1, p2 = (835.0, 352.0), (1150.0, 300.0), (1222.0, 26.0)     # base (below the box) -> tip

    def bez(t):
        u = 1 - t
        return (u * u * p0[0] + 2 * u * t * p1[0] + t * t * p2[0], u * u * p0[1] + 2 * u * t * p1[1] + t * t * p2[1])

    def normal(t):
        dx = 2 * (1 - t) * (p1[0] - p0[0]) + 2 * t * (p2[0] - p1[0])
        dy = 2 * (1 - t) * (p1[1] - p0[1]) + 2 * t * (p2[1] - p1[1])
        n = math.hypot(dx, dy)
        return -dy / n, dx / n, dx / n, dy / n                       # normal (left), tangent

    def width(t, side):
        body = math.sin(math.pi * min(1.0, t ** 0.85)) ** 0.75        # swells through the middle
        tip = smooth(1.0, 0.82, t)                                      # soft point at the tip
        base = smooth(0.0, 0.10, t)
        w = (78.0 if side > 0 else 50.0) * body * tip * (0.35 + 0.65 * base)
        return w

    N = 500
    left, right, ts = [], [], []
    fray_l = fray_r = 0.0
    for i in range(N + 1):
        t = i / N
        cx, cy = bez(t)
        nx, ny, _, _ = normal(t)
        wl, wr = width(t, 1), width(t, -1)
        if t < 0.16:                                                    # wispy afterfeather: ragged edge
            wl *= 0.75 + 0.5 * rnd.random()
            wr *= 0.75 + 0.5 * rnd.random()
        else:                                                           # frayed barb tips along both edges
            if i % 3 == 0:
                fray_l, fray_r = rnd.random() ** 2.5, rnd.random() ** 2.5
            wl *= 1.0 - 0.16 * fray_l
            wr *= 1.0 - 0.16 * fray_r
            if rnd.random() < 0.025:                                    # occasional deeper notch
                wl *= 0.82
        left.append((cx + nx * wl, cy + ny * wl))
        right.append((cx - nx * wr, cy - ny * wr))
        ts.append(t)
    poly = left + right[::-1]

    cov = [0.0] * (W * H)
    SS = 4
    edges = list(zip(poly, poly[1:] + poly[:1]))
    for sy in range(H * SS):
        y = (sy + 0.5) / SS
        xs = []
        for (x1, y1), (x2, y2) in edges:
            if (y1 <= y < y2) or (y2 <= y < y1):
                xs.append(x1 + (y - y1) * (x2 - x1) / (y2 - y1))
        xs.sort()
        row = int(y) * W
        for a, b in zip(xs[0::2], xs[1::2]):
            a, b = max(a, 0.0), min(b, W - 0.001)
            ia, ib = int(a), int(b)
            if ia == ib:
                cov[row + ia] += (b - a) / SS
                continue
            cov[row + ia] += (ia + 1 - a) / SS
            for x in range(ia + 1, ib):
                cov[row + x] += 1.0 / SS
            cov[row + ib] += (b - ib) / SS

    # texture: barb streaks angled back from the shaft, a few splits, softer outer edges, brighter shaft
    curve_len = sum(math.dist(bez(i / 100), bez((i + 1) / 100)) for i in range(100))
    splits = [(rnd.uniform(0.22, 0.88) * curve_len, rnd.choice((1, -1))) for _ in range(13)]
    for y in range(max(0, int(p2[1]) - 2), H):
        for x in range(int(p0[0]) - 90, W):
            k = y * W + x
            c = cov[k]
            if c <= 0:
                continue
            # nearest curve parameter (coarse search on the polyline samples)
            best, bt = 1e9, 0.0
            for i in range(0, N + 1, 5):
                cx, cy = bez(ts[i])
                d = (x - cx) ** 2 + (y - cy) ** 2
                if d < best:
                    best, bt = d, ts[i]
            cx, cy = bez(bt)
            nx, ny, tx, ty = normal(bt)
            side = (x - cx) * nx + (y - cy) * ny                      # signed distance from the shaft
            along = (x - cx) * tx + (y - cy) * ty
            w = width(bt, 1 if side > 0 else -1) or 1.0
            rel = min(1.0, abs(side) / w)
            barb = bt * curve_len + along + abs(side) * 0.75          # constant along each barb (angled back)
            streak = 0.93 + 0.07 * math.cos(barb * 1.3)
            edge_soft = 1.0 - 0.45 * rel ** 2
            gap = 1.0
            for sp, sp_side in splits:                                  # thin splits that follow the barbs
                if (side > 0) == (sp_side > 0) and rel > 0.3:
                    d = abs(barb - sp)
                    if d < 2.5:
                        gap = min(gap, 0.2 + 0.8 * smooth(0.6, 2.5, d) + 0.6 * (1 - smooth(0.3, 0.6, rel)))
            shaft = 1.0 + 0.6 * max(0.0, 1.0 - abs(side) / 2.2)
            cov[k] = min(1.0, c * streak * edge_soft * gap * shaft)
    return cov


def main():
    out = bytearray(W * H * 4)
    feather = feather_mask()
    for y in range(H):
        for x in range(W):
            sd = rounded_rect_sdf(x + 0.5, y + 0.5)
            inside = max(0.0, min(1.0, 0.5 - sd))           # antialiased panel mask
            if inside <= 0:
                continue
            # transparency eases towards the edges: separate, seamless horizontal and vertical falloffs
            fx = smooth(0.0, 1.0, min(x, W - 1 - x) / (W * FADE_X))
            fy = smooth(0.0, 1.0, y / (H * FADE_TOP)) * smooth(0.0, 1.0, (H - 1 - y) / (H * FADE_BOTTOM))
            a = ALPHA_EDGE + (ALPHA_CENTRE - ALPHA_EDGE) * fx * fy
            r, g, b = BASE
            c = dot_coverage(x + 0.5, y + 0.5)
            if c:
                r = r + (DOT[0] - r) * c
                g = g + (DOT[1] - g) * c
                b = b + (DOT[2] - b) * c
                a = min(255, a + 18 * c)
            border = max(0.0, 1.0 - abs(sd + 1.2))           # faint 1-2px rim just inside the edge
            if border:
                r = r + (BORDER[0] - r) * border * 0.6
                g = g + (BORDER[1] - g) * border * 0.6
                b = b + (BORDER[2] - b) * border * 0.6
                a = max(a, 150 * border)
            fcov = feather[y * W + x] * FEATHER_OPACITY
            if fcov:
                fr, fg, fb = FEATHER_COLOUR
                r, g, b = r + (fr - r) * fcov, g + (fg - g) * fcov, b + (fb - b) * fcov
                a = min(255, a + 70 * fcov)
            i = (y * W + x) * 4
            out[i:i + 4] = bytes((int(b), int(g), int(r), int(a * inside)))
    cbg.write_plain(sys.argv[1], W, H, out)
    if len(sys.argv) > 2:
        cbg.write_png(sys.argv[2], W, H, out)
    print(f"wrote {sys.argv[1]}")


if __name__ == "__main__":
    main()
