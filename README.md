# OMR Grader

Offline Android app for printing bubble answer sheets, scanning them with the phone
camera and grading multiple-choice exams. Arabic and English interface.

## Status
| Part | State |
|---|---|
| Answer-sheet layout engine | ✅ prototype (`prototype/layout.py`, `render.py`) |
| Scanning engine | ✅ prototype, tested on synthetic photos (`prototype/detect.py`) |
| Android app (Kotlin, Compose, CameraX, OpenCV, Room) | ⏳ next |

## Planned features (v1)
- Sheets with up to 300 questions on several pages; MCQ with 2–10 options, True/False, sections, a student-ID grid, Arabic headers and options
- Camera scanning with auto-capture, plus a review screen for blank, double or unclear marks
- Answer keys, marks per question, negative marking, cancelled or bonus questions
- Student lists imported from Excel (ID, name, department, stage, group)
- Item analysis: difficulty, discrimination (27 %), corrected point-biserial, KR-20, alpha-if-deleted, SEM, distractors, flagged items
- Exports: class results and item analysis (.xlsx), student report PDFs, sharing through WhatsApp
- Backup and restore through a single file

See [`docs/SHEET_SPEC.md`](docs/SHEET_SPEC.md) for the sheet geometry and scanner algorithm.

## Prototype
```bash
pip install -r prototype/requirements.txt
cd prototype && python3 test_scan.py 10 2000        # accuracy test
```
