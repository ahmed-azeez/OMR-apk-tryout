"""Monte-Carlo accuracy test of the scanner on synthetic phone photos.

usage: python3 test_scan.py [n_sheets] [long_side_px] [hard]
"""
import os, sys, time
import numpy as np
import cv2
from layout import layout, demo_spec, ExamSpec, Section
from synth import make_sheet, photograph
from detect import scan

OUT = os.environ.get("OMR_OUT", "out")
os.makedirs(OUT, exist_ok=True)


def specs():
    yield demo_spec()
    yield ExamSpec("BIG100", "Final exam", [Section("Part 1", 60, "mcq", 5), Section("Part 2", 40, "mcq", 4)], id_digits=6)
    yield ExamSpec("AR50", "امتحان نهائي", [Section("القسم الأول", 50, "mcq", 4)], id_digits=4, arabic_options=True)


def main():
    n = int(sys.argv[1]) if len(sys.argv) > 1 else 10
    long_side = int(sys.argv[2]) if len(sys.argv) > 2 else 2000
    hard = len(sys.argv) > 3
    rng = np.random.default_rng(7)
    tot = dict(sheets=0, failed=0, q=0, silent_wrong=0, flagged=0, id_wrong=0, soft_ok=0, soft=0)
    times = []
    for spec in specs():
        pages = layout(spec)
        for i in range(n):
            page = pages[0]
            sheet, truth, sid, soft = make_sheet(spec, page, len(pages), rng)
            photo = photograph(sheet, rng, long_side, hard)
            t = time.time(); r = scan(photo, page, want_debug=(i == 0)); times.append(time.time() - t)
            tot["sheets"] += 1
            if i == 0:
                cv2.imwrite(f"{OUT}/photo_{spec.exam_id}.jpg", photo)
                if r.debug is not None:
                    cv2.imwrite(f"{OUT}/debug_{spec.exam_id}.jpg", r.debug)
            if not r.ok:
                tot["failed"] += 1; print("FAIL", spec.exam_id, i, r.message); continue
            for q, ans in truth.items():
                tot["q"] += 1
                got, st = sorted(r.answers.get(q, [])), r.status.get(q)
                if q in soft:
                    tot["soft"] += 1
                    tot["soft_ok"] += (got == [] or st == "review")
                    continue
                if st == "review":
                    tot["flagged"] += 1
                elif got != ans:
                    tot["silent_wrong"] += 1
                    print(f"  wrong {spec.exam_id}#{i} q{q}: truth {ans} got {got} st={st} "
                          f"d={[r.darkness[('q', q, o)] for o in range(len(r.darkness) and 2)]} T={r.threshold:.2f}")
            if r.student_id != sid and r.id_status != "review":
                tot["id_wrong"] += 1
                print(f"  id wrong {spec.exam_id}#{i}: {sid} vs {r.student_id}")
    print(tot)
    nq = tot["q"] - tot["soft"]
    if tot["silent_wrong"] or tot["id_wrong"]:
        sys.exit(1)
    print(f"silent error rate {tot['silent_wrong'] / max(nq, 1):.4%}, flagged for review {tot['flagged'] / max(nq, 1):.2%}, "
          f"light marks handled {tot['soft_ok']}/{tot['soft']}, median scan {np.median(times) * 1000:.0f} ms")


if __name__ == "__main__":
    main()
