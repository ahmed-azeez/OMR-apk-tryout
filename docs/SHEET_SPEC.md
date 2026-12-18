# OMR Grader – answer-sheet and scanner specification

The reference implementation is in `prototype/` (Python, tested). The Android app
must reproduce it exactly: the same layout produces the same geometry, and the
scanner uses that geometry.

## 1. Page geometry (A4, millimetres, origin top-left)

| Constant | Value | Meaning |
|---|---|---|
| `P` | 5.3 | row pitch = bubble pitch |
| `BUBBLE_R` | 2.0 | bubble radius (printed outline 0.28 mm) |
| `MARKER` | 3.2 | filled square marker side |
| `ROW0_Y` | 40.0 | y of lattice row 0 |
| `ROWS` | 46 | rows per strip (5k+1) |
| `MARKER_EVERY` | 5 | markers on rows 0, 5, …, 45 (10 marker rows) |
| label right edge | 2.4 P from strip line | question number, right-aligned |
| first bubble | 3.15 P from strip line | |
| right padding | 1.1 P | |

* **Header**: Name / Exam / Date box (bilingual) and a QR code (22 mm, top right)
  containing `OMRG|1|<examId>|<page>/<pages>|<version>`.
* **Lattice**: vertical *lines* separate *strips*. A marker sits on every line at
  every marker row, so each 5-row × 1-strip cell has 4 corner markers. The whole
  lattice is centred horizontally.
* **Strip width** = width of its widest row: MCQ with n options → `3.15P + (n−1)P + 1.1P`;
  True/False uses a 2P bubble pitch. Titles never widen a strip (their font shrinks to fit).
* **Footer**: exam id · version · page, plus filling instructions.

## 2. Content flow
Blocks are placed row by row, top to bottom, strip by strip; strips fill pages left to right.
1. **Student ID** (optional, d digits): header, writing boxes, rows 0–9 (12 rows, unbreakable).
2. For each **section**: title row (kept with ≥ 1 header + 1 question), then groups of
   5 questions, each preceded by an option-header row. If a group breaks across strips,
   the header is repeated at the top of the new strip.
3. Question numbers run continuously across sections.
4. Option labels: `A–J`, or Arabic `أ ب ج د هـ و ز ح ط ي`; True/False → `True False` / `صح خطأ`.

## 3. Scanner pipeline
1. Grayscale, resize so the long side = 2000 px.
2. **Marker candidates**: adaptive threshold (mean, block 51, C 15), all contours;
   keep blobs with fill ≥ 0.6, solidity ≥ 0.9, minAreaRect extent ≥ 0.85 and
   circularity ≤ 0.86 (squares ≈ 0.79, filled discs ≈ 0.89). Keep the dominant size
   cluster (0.55–1.8 × modal area).
3. **Global fit**: for each combination of the 6 best candidates per corner, compute
   the homography from the lattice corners and score it as matched − 0.5 × unexplained
   candidates. The penalty rejects lattices shifted by one cell. Refit with RANSAC on all
   matches twice.
4. **Reject → retake** if < 85 % of markers are found, or a corner is missing and < 92 % are found.
   Missing markers are placed at projection + inverse-distance residual of the 4 nearest found markers.
5. **Illumination flattening**: closing (15 px ellipse) + blur at ¼ scale, then divide.
6. **Bubble location**: bilinear interpolation inside its own 4-marker cell.
7. **Re-centring**: each bubble is searched ±3 px for the position where its printed ring is darkest
   relative to the centre and the surrounding paper (falls back to the prediction for filled bubbles).
8. **Ink measurement** inside 0.70 × radius (excludes the printed ring):
   *ink* = fraction of pixels ≥ 25 % darker than the paper; *p90* = darkness of the darkest 10 %.
9. **Alignment check**: ≥ 75 % of unmarked bubbles must show their ring, otherwise retake.
10. **Decision** (per bubble, *ref* = median p90 of this sheet's marks, i.e. the student's own pen/pencil):
    ink < 4 % → empty; p90/ref < 0.40 and ink < 10 % → erasure (ignored);
    ink ≥ 10 % and p90/ref ≥ 0.62 → **mark**; anything else → unsure.
    Per question: one mark → answer; none → blank; any unsure bubble → **review**;
    one clear fill (ink ≥ 45 %) plus small extras (< 30 %) → keep the clear one, **review**; else multiple.
11. **App**: the measurements of 3 good camera frames of the same page are averaged before deciding.

Measured ink fraction after simulated phone photos (harsh conditions): empty ≤ 0.02; smallest real
mark (1 mm dot) ≥ 0.12; tick ≥ 0.16; slash ≥ 0.22; cross ≥ 0.47; fill ≥ 0.93.

## 4. Test results (synthetic phone photos)
`python3 prototype/test_scan.py N LONG_SIDE [hard]`: perspective, rotation, curl, shadows,
blur, noise, JPEG. Covers pen and pencil fills, partial fills, double marks and erasures.

Marks: pen/pencil fills, partial fills, ticks, crosses, 1 mm dots, scribbles, slashes, small circles,
erasures, double marks (v0.4.0 test, `calibrate.py` + `test_scan.py`).

| Condition | Sheets | Answers graded | Silent errors | Sent to review | Retake |
|---|---|---|---|---|---|
| Normal, 2000 px | 30 | 1,840 | 0 | 5.0 % | 3 % |
| Normal, 1440 px | 30 | 1,840 | 0 | 5.6 % | 3 % |
| Harsh, 2000 px | 45 | 2,810 | 0 | 4.9 % | 2 % |
| Harsh, 1440 px | 30 | 1,740 | 0 | 6.7 % | 10 % |

Most reviews come from the deliberately included erasures and double marks.

The design rule is that the scanner **never guesses**: an uncertain frame is retaken, and an
uncertain answer is sent to the review screen. The app therefore scans full-resolution stills,
not preview frames.
