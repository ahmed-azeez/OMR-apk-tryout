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


RING_SAMPLES = 32
_ANG = np.linspace(0, 2 * np.pi, RING_SAMPLES, endpoint=False)
_COS, _SIN = np.cos(_ANG), np.sin(_ANG)
INK_T = 0.25          # a pixel is "ink" if it is >= 25 % darker than the paper around it
STRONG_T = 0.45


def _ring_mean(flat, cx, cy, rad):
    xs = np.clip((cx + rad * _COS).astype(np.int32), 0, flat.shape[1] - 1)
    ys = np.clip((cy + rad * _SIN).astype(np.int32), 0, flat.shape[0] - 1)
    return float(flat[ys, xs].mean())


def measure_bubble(flat, cx, cy, R, search=3):
    """Re-centre on the printed ring, then measure ink inside it.
    returns (ink, strong, fill, ring_contrast, cx, cy)
      ink    = fraction of interior pixels darker than paper by >= INK_T
      strong = darkness of the darkest 10 % of the interior (how dark the ink is)
      fill   = mean darkness of the interior
    """
    best, bx, by = -1e9, cx, cy
    for dy in range(-search, search + 1):
        for dx in range(-search, search + 1):
            x, y = cx + dx, cy + dy
            on = min(_ring_mean(flat, x, y, R * k) for k in (0.94, 1.0, 1.06))
            off = 0.5 * (_ring_mean(flat, x, y, R * 0.62) + _ring_mean(flat, x, y, R * 1.42))
            c = off - on - 0.4 * (abs(dx) + abs(dy))      # mild preference for the predicted spot
            if c > best:
                best, bx, by = c, x, y
    if best < 10:            # ring not visible (filled bubble or blur): keep the prediction
        bx, by = cx, cy
    r = 0.70 * R
    x0, x1 = int(np.floor(bx - r)), int(np.ceil(bx + r)) + 1
    y0, y1 = int(np.floor(by - r)), int(np.ceil(by + r)) + 1
    x0c, y0c = max(0, x0), max(0, y0)
    patch = flat[y0c:max(y0c, y1), x0c:max(x0c, x1)].astype(np.float32)
    if patch.size == 0:
        return 0.0, 0.0, 0.0, best, bx, by
    yy, xx = np.mgrid[y0c:y0c + patch.shape[0], x0c:x0c + patch.shape[1]]
    m = (xx - bx) ** 2 + (yy - by) ** 2 <= r * r
    dk = 1.0 - patch[m] / 255.0
    return float((dk >= INK_T).mean()), float(np.percentile(dk, 90)), float(dk.mean()), best, bx, by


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
    features: object = None
    keys: list = field(default_factory=list)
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

    # --- 4/5. locate + measure bubbles --------------------------------------
    ys_m = [ROW0_Y + r * P for r in page.marker_rows]
    lx = page.lines_x
    keys_b, centres, feats = [], [], []
    ring_cs = []
    for bb in page.bubbles:
        li = bb.strip
        k = min(bb.row // MARKER_EVERY, n_bands - 2)
        c00, c10 = img_pts[idx(li, k)], img_pts[idx(li + 1, k)]
        c01, c11 = img_pts[idx(li, k + 1)], img_pts[idx(li + 1, k + 1)]
        u = (bb.x - lx[li]) / (lx[li + 1] - lx[li])
        v = (bb.y - ys_m[k]) / (ys_m[k + 1] - ys_m[k])
        cx, cy = _bilinear(c00, c10, c01, c11, u, v)
        px_per_mm = np.linalg.norm(c01 - c00) / (ys_m[k + 1] - ys_m[k])
        R = BUBBLE_R * px_per_mm
        ink, strong, fill, rc, bx, by = measure_bubble(flat, cx, cy, R)
        keys_b.append((bb.kind, bb.key, bb.opt))
        centres.append((bx, by, R))
        feats.append((ink, strong, fill))
        ring_cs.append(rc)
    feats = np.array(feats)
    res.features = feats
    res.keys = keys_b

    # alignment check: unmarked bubbles must show their printed ring
    empty = feats[:, 0] < 0.03
    if empty.sum() >= 10:
        res.alignment = float((np.array(ring_cs)[empty] > 12).mean())
        if res.alignment < 0.75:
            res.message = f"retake: alignment {res.alignment:.0%}"
            return res
    decide(res, keys_b, feats)
    res.ok = True
    if want_debug:
        dbg = img.copy()
        for (x, y) in img_pts:
            cv2.drawMarker(dbg, (int(x), int(y)), (255, 0, 0), cv2.MARKER_CROSS, 18, 2)
        for (cx, cy, r), (kind, key, opt), f in zip(centres, keys_b, feats):
            stt = res.states[(kind, key, opt)]
            on = stt == "mark"
            col = (0, 160, 255) if stt == "unsure" else ((0, 200, 0) if on else (0, 0, 255))
            cv2.circle(dbg, (int(cx), int(cy)), int(r), col, 2 if on else 1)
        res.debug = dbg
    return res


MARK_INK = 0.10       # >= 10 % of the interior inked  -> a mark (tick, dot, cross, fill ...)
UNSURE_INK = 0.04     # 4-10 % -> a human should look
ERASED_REL = 0.40     # ink much fainter than this student's own marks -> erased, ignore
FAINT_REL = 0.62      # 0.40-0.62 of the student's mark darkness -> unsure
DOMINANT = 0.45       # a clear fill/heavy mark ...
STRAY = 0.30          # ... next to marks covering < 30 % of the interior -> prefer the clear one, but flag


def bubble_state(f, ref):
    """'empty' | 'erased' | 'unsure' | 'mark'  from (ink, p90 darkness, mean)."""
    ink, p90 = f[0], f[1]
    if ink < UNSURE_INK:
        return "empty"
    rel = p90 / ref
    if rel < ERASED_REL:
        # faint smudge: ignore if small, but a large faint area could be a light real mark -> ask
        return "erased" if ink < MARK_INK else "unsure"
    if ink >= MARK_INK and rel >= FAINT_REL:
        return "mark"
    return "unsure"


def decide(res, keys_b, feats):
    """Turn per-bubble ink measurements into answers + statuses."""
    marks_p90 = [f[1] for f in feats if f[0] >= MARK_INK]
    ref = float(np.median(marks_p90)) if marks_p90 else 0.6
    res.ref = ref
    groups = {}
    for (kind, key, opt), f in zip(keys_b, feats):
        groups.setdefault((kind, key), []).append((opt, f, bubble_state(f, ref)))
    res.darkness = {k: round(float(f[0]), 3) for k, f in zip(keys_b, feats)}
    res.states = {k: bubble_state(f, ref) for k, f in zip(keys_b, feats)}
    id_digits = {}
    for (kind, key), lst in groups.items():
        marked = [(o, f) for o, f, s in lst if s == "mark"]
        unsure = [o for o, f, s in lst if s == "unsure"]
        ans = sorted(o for o, _ in marked)
        if len(marked) == 0:
            st = "review" if unsure else "blank"
        elif len(marked) == 1:
            st = "review" if unsure else "ok"
        else:
            top = max(marked, key=lambda t: t[1][0])
            others = [f[0] for o, f in marked if o != top[0]]
            if top[1][0] >= DOMINANT and max(others) < STRAY and max(others) < 0.5 * top[1][0]:
                ans, st = [top[0]], "review"      # one clear answer + small extra mark: keep the clear one, ask
            else:
                st = "multi"
        if kind == "q":
            res.answers[key] = ans
            res.status[key] = st
        else:
            id_digits[key] = (ans, st)
    if id_digits:
        digits, sts = [], []
        for pos in sorted(id_digits):
            mk_, st = id_digits[pos]
            digits.append(str(mk_[0]) if len(mk_) == 1 else "?")
            sts.append(st)
        res.student_id = "".join(digits)
        res.id_status = "ok" if all(x == "ok" for x in sts) else "review"
    res.ok = True
