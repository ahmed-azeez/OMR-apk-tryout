"""OMR Grader - scanning engine (reference implementation, ported 1:1 to Kotlin).

Pipeline
  1. normalise: grayscale, resize (long side 2000 px), flatten illumination
  2. marker candidates: filled, near-square blobs of similar size
  3. global fit: try corner-candidate combinations, keep the homography that
     explains the most lattice markers; refit on all matched markers
  4. local geometry: each bubble is located by bilinear interpolation inside
     its own 4-marker cell (absorbs paper curl and lens distortion)
  5. fill measure: mean darkness in an inner disk (excludes printed outline)
  6. decision: adaptive threshold from the sheet's own bubble distribution;
     flags blank / multiple / ambiguous answers for manual review
"""
from __future__ import annotations
import itertools
from dataclasses import dataclass, field
import numpy as np
import cv2
from layout import Page, P, BUBBLE_R, MARKER, ROWS, MARKER_EVERY, ROW0_Y

WORK = 2000


@dataclass
class ScanResult:
    ok: bool
    message: str = ""
    answers: dict = field(default_factory=dict)      # q -> list[int] marked options
    status: dict = field(default_factory=dict)       # q -> ok|blank|multi|review
    student_id: str = ""
    id_status: str = ""
    darkness: dict = field(default_factory=dict)     # (kind,key,opt) -> value
    threshold: float = 0.0
    markers_found: int = 0
    markers_expected: int = 0
    qr: str = ""
    alignment: float = 0.0
    debug: np.ndarray | None = None


def _candidates(gray):
    """Filled square blobs -> (centres Nx2, areas)."""
    bw = cv2.adaptiveThreshold(gray, 255, cv2.ADAPTIVE_THRESH_MEAN_C,
                               cv2.THRESH_BINARY_INV, 51, 15)
    cnts, _ = cv2.findContours(bw, cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
    pts, areas = [], []
    for c in cnts:
        a = cv2.contourArea(c)
        if a < 40:
            continue
        x, y, w, h = cv2.boundingRect(c)
        if not 0.6 < w / h < 1.6:
            continue
        hull = cv2.convexHull(c)
        ha = cv2.contourArea(hull)
        if ha <= 0 or a / ha < 0.9:
            continue
        rect = cv2.minAreaRect(c)
        ra = rect[1][0] * rect[1][1]
        if ra <= 0 or a / ra < 0.85:         # measured: squares >=0.89, filled discs <=0.81
            continue
        per = cv2.arcLength(c, True)
        if 4 * np.pi * a / (per * per) > 0.86:   # circularity: squares ~0.79, discs ~0.89
            continue
        roi = bw[y:y + h, x:x + w]
        if cv2.countNonZero(roi) / float(w * h) < 0.6:
            continue
        m = cv2.moments(c)
        pts.append((m["m10"] / m["m00"], m["m01"] / m["m00"]))
        areas.append(a)
    return np.array(pts, np.float32).reshape(-1, 2), np.array(areas)


def _match(expected_img, cands, tol):
    """nearest candidate for each projected marker within tol; returns idx or -1"""
    if len(cands) == 0:
        return np.full(len(expected_img), -1)
    d = np.linalg.norm(expected_img[:, None, :] - cands[None, :, :], axis=2)
    j = d.argmin(1)
    ok = d[np.arange(len(j)), j] < tol
    return np.where(ok, j, -1)


def _bilinear(c00, c10, c01, c11, u, v):
    return (1 - u) * (1 - v) * c00 + u * (1 - v) * c10 + (1 - u) * v * c01 + u * v * c11


def scan(img_bgr: np.ndarray, page: Page, want_debug=False) -> ScanResult:
    h0, w0 = img_bgr.shape[:2]
    s = WORK / max(h0, w0)
    img = cv2.resize(img_bgr, (int(w0 * s), int(h0 * s)),
                     interpolation=cv2.INTER_AREA if s < 1 else cv2.INTER_CUBIC)
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)

    res = ScanResult(ok=False)
    qr, _, _ = cv2.QRCodeDetector().detectAndDecode(gray)
    res.qr = qr or ""

    # --- 2. marker candidates, keep the dominant size cluster -------------
    cands, areas = _candidates(gray)
    if len(cands) < 4:
        res.message = "no markers"
        return res

    mk = page.markers()
    ref = np.array([(x, y) for _, _, x, y in mk], np.float32)
    res.markers_expected = len(ref)
    n_lines = len(page.lines_x)
    n_bands = len(page.marker_rows)

    def idx(li, k):
        return li * n_bands + k

    corners_ref = ref[[idx(0, 0), idx(n_lines - 1, 0), idx(0, n_bands - 1), idx(n_lines - 1, n_bands - 1)]]

    # size filter: markers should be the most common square size; take median
    # of the largest-count area bin (robust against QR modules / noise)
    la = np.log(areas)
    hist, edges = np.histogram(la, bins=20)
    b = hist.argmax()
    centre = np.exp((edges[b] + edges[b + 1]) / 2)
    keep = (areas > centre * 0.55) & (areas < centre * 1.8)
    cands = cands[keep]
    if len(cands) < 4:
        res.message = "too few markers"
        return res

    # --- 3. corner hypotheses -----------------------------------------------
    sx, sy = cands[:, 0], cands[:, 1]
    keys = [sx + sy, -sx + sy, sx - sy, -sx - sy]      # TL, TR, BL, BR (minimise)
    tops = [np.argsort(k)[:6] for k in keys]   # QR / header blobs may outrank a true corner
    best = (-1e9, None)
    mm_scale_guess = np.sqrt(centre) / MARKER
    tol = P * mm_scale_guess * 0.45
    for combo in itertools.product(*tops):
        if len(set(combo)) < 4:
            continue
        src = corners_ref
        dst = cands[list(combo)]
        H, _ = cv2.findHomography(src, dst, 0)
        if H is None:
            continue
        proj = cv2.perspectiveTransform(ref[None], H)[0]
        mt = _match(proj, cands, tol)
        n = int((mt >= 0).sum())
        # a lattice shifted by one step also matches most markers; penalise
        # marker-like blobs that the hypothesis leaves unexplained
        score = n - 0.5 * (len(cands) - len(set(mt[mt >= 0].tolist())))
        if score > best[0]:
            best = (score, H)
    _, H = best
    n = int((_match(cv2.perspectiveTransform(ref[None], H)[0], cands, tol) >= 0).sum()) if H is not None else 0
    if H is None or n < 0.6 * len(ref):
        res.message = f"sheet not found ({n}/{len(ref)} markers)"
        return res

    # refit on all matches, twice
    for _ in range(2):
        proj = cv2.perspectiveTransform(ref[None], H)[0]
        m = _match(proj, cands, tol)
        sel = m >= 0
        H2, _ = cv2.findHomography(ref[sel], cands[m[sel]], cv2.RANSAC, tol * 0.5)
        if H2 is not None:
            H = H2
    proj = cv2.perspectiveTransform(ref[None], H)[0]
    m = _match(proj, cands, tol * 0.8)
    found = m >= 0
    img_pts = proj.copy()
    img_pts[found] = cands[m[found]]
    res.markers_found = int(found.sum())
    corner_idx = [idx(0, 0), idx(n_lines - 1, 0), idx(0, n_bands - 1), idx(n_lines - 1, n_bands - 1)]
    corners_ok = found[corner_idx].all() or res.markers_found >= 0.92 * len(ref)
    if res.markers_found < 0.85 * len(ref) or not corners_ok:
        res.message = f"retake: {res.markers_found}/{len(ref)} markers visible"
        return res
    # missing markers: projection + residual of nearest detected neighbours
    if (~found).any():
        resid = img_pts[found] - proj[found]
        fr = ref[found]
        for i in np.where(~found)[0]:
            d = np.linalg.norm(fr - ref[i], axis=1)
            nn = np.argsort(d)[:4]
            w = 1.0 / (d[nn] + 1e-3)
            img_pts[i] = proj[i] + (resid[nn] * w[:, None]).sum(0) / w.sum()

    # --- 1b. flatten illumination ------------------------------------------
    small = cv2.resize(gray, None, fx=0.25, fy=0.25, interpolation=cv2.INTER_AREA)
    bg = cv2.morphologyEx(small, cv2.MORPH_CLOSE, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (15, 15)))
    bg = cv2.GaussianBlur(bg, (0, 0), 5)
    bg = cv2.resize(bg, (gray.shape[1], gray.shape[0]), interpolation=cv2.INTER_LINEAR)
    flat = cv2.divide(gray, np.maximum(bg, 1), scale=255)

    # --- 4/5. sample bubbles --------------------------------------------------
    ys_m = [ROW0_Y + r * P for r in page.marker_rows]
    lx = page.lines_x
    vals, keys_b, centres = [], [], []
    yy, xx = np.mgrid[-12:13, -12:13]
    for bb in page.bubbles:
        li = bb.strip
        k = min(bb.row // MARKER_EVERY, n_bands - 2)
        c00, c10 = img_pts[idx(li, k)], img_pts[idx(li + 1, k)]
        c01, c11 = img_pts[idx(li, k + 1)], img_pts[idx(li + 1, k + 1)]
        u = (bb.x - lx[li]) / (lx[li + 1] - lx[li])
        v = (bb.y - ys_m[k]) / (ys_m[k + 1] - ys_m[k])
        cx, cy = _bilinear(c00, c10, c01, c11, u, v)
        px_per_mm = np.linalg.norm(c01 - c00) / (ys_m[k + 1] - ys_m[k])
        r = BUBBLE_R * px_per_mm * 0.62
        x0, y0 = int(round(cx)), int(round(cy))
        R = int(np.ceil(r)) + 1
        patch = flat[max(0, y0 - R):y0 + R + 1, max(0, x0 - R):x0 + R + 1].astype(np.float32)
        if patch.size == 0:
            vals.append(0.0)
        else:
            py, px = np.mgrid[0:patch.shape[0], 0:patch.shape[1]]
            mask = (px + max(0, x0 - R) - cx) ** 2 + (py + max(0, y0 - R) - cy) ** 2 <= r * r
            vals.append(1.0 - float(patch[mask].mean()) / 255.0 if mask.any() else 0.0)
        keys_b.append((bb.kind, bb.key, bb.opt))
        centres.append((cx, cy, r))
    vals = np.array(vals)

    # --- 6. decide -----------------------------------------------------------
    v8 = np.clip(vals * 255, 0, 255).astype(np.uint8).reshape(-1, 1)
    t_otsu, _ = cv2.threshold(v8, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
    T = float(np.clip(t_otsu / 255.0, 0.30, 0.55))
    if vals.max() < 0.30:
        T = 0.40
    # typical darkness of a real fill on THIS sheet (pen vs pencil, lighting)
    F = float(np.median(vals[vals >= T])) if (vals >= T).any() else 0.7
    T = max(T, 0.5 * F)
    lo, hi = 0.33 * F, 0.68 * F          # anything here needs a human look
    # alignment check: on empty bubbles the printed ring must sit where we
    # think it is (ring darker than both centre and surrounding paper)
    ring_ok, n_empty = 0, 0
    ang = np.linspace(0, 2 * np.pi, 24, endpoint=False)
    for (cx, cy, r), v in zip(centres, vals):
        if v > lo:
            continue
        R0 = r / 0.62
        def ring(k):
            xs = np.clip((cx + k * R0 * np.cos(ang)).astype(int), 0, flat.shape[1] - 1)
            ys = np.clip((cy + k * R0 * np.sin(ang)).astype(int), 0, flat.shape[0] - 1)
            return flat[ys, xs].astype(np.float32).mean()
        on = min(ring(0.95), ring(1.0), ring(1.05))
        off = (ring(0.6) + ring(1.45)) / 2
        n_empty += 1
        ring_ok += (off - on) > 12
    res.alignment = ring_ok / max(n_empty, 1)
    if n_empty >= 10 and res.alignment < 0.8:
        res.message = f"retake: alignment {res.alignment:.0%}"
        return res
    res.threshold = T
    res.darkness = dict(zip(keys_b, vals.round(3).tolist()))

    groups: dict = {}
    for (kind, key, opt), v in zip(keys_b, vals):
        groups.setdefault((kind, key), []).append((opt, v))
    id_digits = {}
    for (kind, key), lst in groups.items():
        marked = [o for o, v in lst if v >= T]
        unsure = [o for o, v in lst if lo < v < hi]
        if unsure:
            st = "review"
        elif len(marked) == 0:
            st = "blank"
        elif len(marked) > 1:
            st = "multi"
        else:
            st = "ok"
        if kind == "q":
            res.answers[key] = marked
            res.status[key] = st
        else:
            id_digits[key] = (marked, st)
    if id_digits:
        digits, sts = [], []
        for pos in sorted(id_digits):
            mk_, st = id_digits[pos]
            digits.append(str(mk_[0]) if len(mk_) == 1 else "?")
            sts.append(st)
        res.student_id = "".join(digits)
        res.id_status = "ok" if all(x == "ok" for x in sts) else "review"

    res.ok = True
    if want_debug:
        dbg = img.copy()
        for (x, y) in img_pts:
            cv2.drawMarker(dbg, (int(x), int(y)), (255, 0, 0), cv2.MARKER_CROSS, 18, 2)
        for (cx, cy, r), (kind, key, opt), v in zip(centres, keys_b, vals):
            col = (0, 200, 0) if v >= T else (0, 0, 255)
            cv2.circle(dbg, (int(cx), int(cy)), int(r / 0.62), col, 2 if v >= T else 1)
        res.debug = dbg
    return res
