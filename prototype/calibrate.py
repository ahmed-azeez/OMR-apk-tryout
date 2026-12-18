"""Ink-fraction distribution per mark style after simulated phone photos."""
import sys
import numpy as np
from layout import layout, ExamSpec, Section
from synth import page_image, mark, fill, photograph
from detect import scan

KINDS = ["fill", "partial", "tick", "cross", "dot", "scribble", "slash", "ring", "pencil_light", "erased"]
rng = np.random.default_rng(int(sys.argv[2]) if len(sys.argv) > 2 else 11)
spec = ExamSpec("CAL", "cal", [Section("", 60, "mcq", 5)], id_digits=0)
page = layout(spec)[0]
hard = len(sys.argv) > 1 and sys.argv[1] == "hard"
vals = {k: [] for k in KINDS + ["empty"]}
fails = 0
MODE = int(sys.argv[3]) if len(sys.argv) > 3 else 0
for it in range(8):
    img = page_image(spec, page, 1)
    lab = {}
    for b in page.bubbles:
        if b.opt == 0:
            k = KINDS[(b.key + it) % len(KINDS)]
            o = int(rng.integers(5))
            bb = [x for x in page.bubbles if x.key == b.key][o]
            if k == "pencil_light": fill(img, bb.x, bb.y, rng, strength=0.6)
            elif k == "erased": fill(img, bb.x, bb.y, rng, strength=0.15)
            else: mark(img, bb.x, bb.y, rng, k)
            lab[(b.key, o)] = k
    r = scan(photograph(img, rng, 2000, hard), page)
    if r.features is None: fails += 1; continue
    for (kind, key, opt), f in zip(r.keys, r.features):
        vals[lab.get((key, opt), "empty")].append(f[0] if MODE == 0 else f[1] / max(1e-3, np.median([g[1] for g in r.features if g[0] >= 0.5])))
print("retakes", fails)
for k, v in vals.items():
    v = np.array(v)
    if len(v): print(f"{k:13s} n={len(v):5d}  min={v.min():.3f}  p1={np.percentile(v,1):.3f}  p5={np.percentile(v,5):.3f}  med={np.median(v):.3f}  p99={np.percentile(v,99):.3f}  max={v.max():.3f}")
