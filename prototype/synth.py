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
    tone = int(rng.uniform(25, 110) + (1 - strength) * 140)
    mask = np.zeros(img.shape[:2], np.uint8)
    cv2.ellipse(mask, (int(cx), int(cy)), (int(r * rng.uniform(0.9, 1.1)), int(r)),
                rng.uniform(0, 180), 0, 360, 255, -1, cv2.LINE_AA)
    sl = mask > 0
    noise = rng.normal(0, 18, sl.sum())
    img[sl] = np.clip(np.minimum(img[sl].astype(int), (tone + noise)[:, None]), 0, 255).astype(np.uint8)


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
            o = int(rng.integers(len(bs))); fill(img, bs[o].x, bs[o].y, rng); truth[key] = [o]
        elif u < 0.89:
            truth[key] = []
        elif u < 0.93:
            o1, o2 = rng.choice(len(bs), 2, replace=False)
            fill(img, bs[o1].x, bs[o1].y, rng); fill(img, bs[o2].x, bs[o2].y, rng)
            truth[key] = sorted([int(o1), int(o2)])
        elif u < 0.97:   # partially filled but clearly intended
            o = int(rng.integers(len(bs))); fill(img, bs[o].x, bs[o].y, rng, coverage=0.65); truth[key] = [o]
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
