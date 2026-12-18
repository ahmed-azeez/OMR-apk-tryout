"""Synthetic 'phone photos' of filled sheets, for testing the scanner."""
import numpy as np
import cv2
import cairocffi as cairo
from layout import PAGE_W, PAGE_H, BUBBLE_R
from render import draw_page

PXMM = 8.0


def page_image(spec, page, n_pages):
    w, h = int(PAGE_W * PXMM), int(PAGE_H * PXMM)
    surf = cairo.ImageSurface(cairo.FORMAT_RGB24, w, h)
    ctx = cairo.Context(surf); ctx.scale(PXMM, PXMM)
    draw_page(ctx, spec, page, n_pages)
    buf = np.frombuffer(surf.get_data(), np.uint8).reshape(h, surf.get_stride() // 4, 4)[:, :w, :3]
    return cv2.cvtColor(buf.copy(), cv2.COLOR_RGB2BGR)


def fill(img, x, y, rng, strength=1.0, coverage=1.0):
    """pencil/pen mark centred on bubble (mm coords)."""
    cx, cy = x * PXMM + rng.normal(0, 1.5), y * PXMM + rng.normal(0, 1.5)
    r = BUBBLE_R * PXMM * rng.uniform(0.85, 1.1) * np.sqrt(coverage)
    if strength < 0.3:      # erased mark: faint graphite smudge
        tone = int(rng.uniform(170, 225))
    else:
        tone = int(rng.uniform(25, 110) + (1 - strength) * 140)
    mask = np.zeros(img.shape[:2], np.uint8)
    cv2.ellipse(mask, (int(cx), int(cy)), (int(r * rng.uniform(0.9, 1.1)), int(r)),
                rng.uniform(0, 180), 0, 360, 255, -1, cv2.LINE_AA)
    sl = mask > 0
    noise = rng.normal(0, 18, sl.sum())
    img[sl] = np.clip(np.minimum(img[sl].astype(int), (tone + noise)[:, None]), 0, 255).astype(np.uint8)


MARK_KINDS = ["fill", "fill", "fill", "partial", "tick", "cross", "dot", "scribble", "slash", "ring"]


def mark(img, x, y, rng, kind):
    """Draw one student mark of a given style inside the bubble at (x, y) mm."""
    if kind in ("fill", "partial"):
        fill(img, x, y, rng, coverage=1.0 if kind == "fill" else rng.uniform(0.35, 0.6)); return
    pencil = rng.random() < 0.4
    tone = int(rng.uniform(85, 140) if pencil else rng.uniform(15, 70))
    th = max(2, int(round(rng.uniform(0.35, 0.6) * PXMM)))     # stroke width 0.35-0.6 mm
    R = BUBBLE_R * PXMM
    cx, cy = x * PXMM + rng.normal(0, 1.0), y * PXMM + rng.normal(0, 1.0)
    layer = np.full(img.shape[:2], 255, np.uint8)
    def P(dx, dy):
        return (int(round(cx + dx * R)), int(round(cy + dy * R)))
    if kind == "tick":
        s = rng.uniform(0.45, 0.8)
        cv2.polylines(layer, [np.array([P(-0.5 * s, 0), P(-0.1 * s, 0.45 * s), P(0.6 * s, -0.55 * s)])], False, tone, th, cv2.LINE_AA)
    elif kind == "cross":
        s = rng.uniform(0.4, 0.75)
        cv2.line(layer, P(-s, -s), P(s, s), tone, th, cv2.LINE_AA); cv2.line(layer, P(-s, s), P(s, -s), tone, th, cv2.LINE_AA)
    elif kind == "slash":
        s = rng.uniform(0.5, 0.8)
        cv2.line(layer, P(-s * 0.7, s * 0.7), P(s * 0.7, -s * 0.7), tone, th, cv2.LINE_AA)
    elif kind == "dot":
        cv2.circle(layer, P(rng.uniform(-0.2, 0.2), rng.uniform(-0.2, 0.2)), int(rng.uniform(0.25, 0.45) * R), tone, -1, cv2.LINE_AA)
    elif kind == "ring":     # small circle drawn inside the bubble
        cv2.circle(layer, P(0, 0), int(rng.uniform(0.35, 0.55) * R), tone, th, cv2.LINE_AA)
    elif kind == "scribble":
        pts = [P(*rng.uniform(-0.55, 0.55, 2)) for _ in range(int(rng.integers(4, 8)))]
        cv2.polylines(layer, [np.array(pts)], False, tone, th, cv2.LINE_AA)
    img[:] = np.minimum(img, layer[..., None])


def make_sheet(spec, page, n_pages, rng):
    """returns image + truth {q: [opts]} + id string + set of 'soft' questions"""
    img = page_image(spec, page, n_pages)
    truth, soft = {}, set()
    qs = {}
    for b in page.bubbles:
        qs.setdefault((b.kind, b.key), []).append(b)
    sid = ""
    for (kind, key), bs in sorted(qs.items(), key=lambda t: (t[0][0], t[0][1])):
        if kind == "id":
            d = int(rng.integers(0, 10)); sid += str(d)
            fill(img, bs[d].x, bs[d].y, rng)
            continue
        u = rng.random()
        if u < 0.84:
            o = int(rng.integers(len(bs))); mark(img, bs[o].x, bs[o].y, rng, MARK_KINDS[int(rng.integers(len(MARK_KINDS)))]); truth[key] = [o]
        elif u < 0.89:
            truth[key] = []
        elif u < 0.93:
            o1, o2 = rng.choice(len(bs), 2, replace=False)
            mark(img, bs[o1].x, bs[o1].y, rng, MARK_KINDS[int(rng.integers(len(MARK_KINDS)))])
            mark(img, bs[o2].x, bs[o2].y, rng, MARK_KINDS[int(rng.integers(len(MARK_KINDS)))])
            truth[key] = sorted([int(o1), int(o2)])
        elif u < 0.97:   # pencil fill, light hand
            o = int(rng.integers(len(bs))); fill(img, bs[o].x, bs[o].y, rng, strength=0.6); truth[key] = [o]
        else:            # erased / very light mark -> blank or flagged
            o = int(rng.integers(len(bs))); fill(img, bs[o].x, bs[o].y, rng, strength=0.15)
            truth[key] = []; soft.add(key)
    return img, truth, sid, soft


def photograph(sheet, rng, out_long=2000, hard=False):
    h, w = sheet.shape[:2]
    OW, OH = int(out_long * 0.75), out_long
    # background
    bg = np.full((OH, OW, 3), rng.integers(40, 160, 3), np.uint8)
    bg = cv2.add(bg, rng.normal(0, 12, bg.shape).astype(np.int16).clip(0, 255).astype(np.uint8))
    # perspective
    fill_frac = rng.uniform(0.78, 0.92) if not hard else rng.uniform(0.7, 0.9)
    sw, sh = OW * fill_frac, OH * fill_frac * (OW / OH) * (h / w) * (OH / OW) * 0.75 / 0.75
    sh = min(sh, OH * 0.95); sw = sh * w / h
    x0, y0 = (OW - sw) / 2, (OH - sh) / 2
    j = (0.06 if hard else 0.035) * OW
    dst = np.float32([[x0, y0], [x0 + sw, y0], [x0, y0 + sh], [x0 + sw, y0 + sh]]) + rng.uniform(-j, j, (4, 2)).astype(np.float32)
    src = np.float32([[0, 0], [w, 0], [0, h], [w, h]])
    if rng.random() < 0.5:   # sometimes rotate a few degrees more
        ang = np.deg2rad(rng.uniform(-6, 6)); c = dst.mean(0)
        Rm = np.array([[np.cos(ang), -np.sin(ang)], [np.sin(ang), np.cos(ang)]])
        dst = ((dst - c) @ Rm.T + c).astype(np.float32)
    M = cv2.getPerspectiveTransform(src, dst)
    warped = cv2.warpPerspective(sheet, M, (OW, OH), borderValue=0)
    mask = cv2.warpPerspective(np.full((h, w), 255, np.uint8), M, (OW, OH))
    img = np.where(mask[..., None] > 0, warped, bg)
    # paper curl
    amp = rng.uniform(0, 14 if hard else 7) * out_long / 2000
    yy, xx = np.mgrid[0:OH, 0:OW].astype(np.float32)
    mapy = yy + amp * np.sin(xx / OW * np.pi * rng.uniform(0.8, 1.6))
    mapx = xx + amp * 0.5 * np.sin(yy / OH * np.pi * rng.uniform(0.8, 1.6))
    img = cv2.remap(img, mapx, mapy, cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE)
    # lighting gradient + shadow
    gx = np.linspace(rng.uniform(0.55, 1), rng.uniform(0.75, 1), OW, dtype=np.float32)
    gy = np.linspace(rng.uniform(0.7, 1), rng.uniform(0.6, 1), OH, dtype=np.float32)
    light = gy[:, None] * gx[None, :]
    if rng.random() < 0.5:
        cx, cy = rng.uniform(0, OW), rng.uniform(0, OH)
        light *= 1 - (0.35 if hard else 0.25) * np.exp(-(((xx - cx) ** 2 + (yy - cy) ** 2) / (2 * (OW * 0.2) ** 2)))
    img = (img.astype(np.float32) * light[..., None]).clip(0, 255).astype(np.uint8)
    img = cv2.GaussianBlur(img, (0, 0), rng.uniform(0.4, 1.4 if hard else 1.0))
    img = cv2.add(img.astype(np.int16), rng.normal(0, rng.uniform(2, 7), img.shape).astype(np.int16)).clip(0, 255).astype(np.uint8)
    ok, enc = cv2.imencode(".jpg", img, [cv2.IMWRITE_JPEG_QUALITY, int(rng.integers(60, 92))])
    return cv2.imdecode(enc, cv2.IMREAD_COLOR)
