"""OMR Grader - answer-sheet layout engine (reference implementation).

All coordinates are in millimetres on an A4 page (origin top-left).
The Kotlin app re-implements exactly this algorithm; keep both in sync
(see docs/SHEET_SPEC.md).

Sheet anatomy (modelled on the user's reference sheet):
  * a header box (Name / Exam / Date) and a QR code (exam id, page, version)
  * a lattice of filled square markers: vertical "lines" separate strips,
    and markers sit on every line at every 5th row (rows 0,5,10,...).
    Each 5-row x 1-strip cell is bounded by 4 markers, which lets the
    scanner correct perspective *locally* (paper curl, uneven photos).
  * content flows row by row, strip by strip: ID block, section titles,
    option headers (repeated every 5 questions and at the top of a strip),
    question rows.
"""
from __future__ import annotations
from dataclasses import dataclass, field, asdict
import json

# ---- geometry constants (mm) ---------------------------------------------
PAGE_W, PAGE_H = 210.0, 297.0
MARGIN_X = 10.0
P = 5.3                 # row pitch and bubble pitch
BUBBLE_R = 2.0          # bubble radius
MARKER = 3.2            # marker square side
ROW0_Y = 40.0           # y of lattice row 0
ROWS = 46               # rows per strip (must be 5k+1)
MARKER_EVERY = 5
LABEL_RIGHT = 2.4 * P   # question-number right edge, from strip line
FIRST_BUBBLE = 3.15 * P # first bubble centre, from strip line
RIGHT_PAD = 1.1 * P
GROUP = 5               # questions per option-header group

LATIN = "ABCDEFGHIJ"
ARABIC = ["أ", "ب", "ج", "د", "هـ", "و", "ز", "ح", "ط", "ي"]


@dataclass
class Section:
    title: str
    count: int
    kind: str = "mcq"        # "mcq" | "tf"
    options: int = 4         # mcq: 2..10


@dataclass
class ExamSpec:
    exam_id: str
    title: str
    sections: list[Section]
    id_digits: int = 0       # 0 = no student-ID block
    arabic_options: bool = False
    version: str = "A"


@dataclass
class Bubble:
    kind: str        # "q" or "id"
    key: int         # question number (1-based) or ID digit position (0-based)
    opt: int         # option index; for ID, the digit value 0..9
    x: float
    y: float
    strip: int
    row: int


@dataclass
class Text:
    x: float
    y: float
    s: str
    align: str = "c"     # "c" | "r" | "l"
    size: float = 2.7


@dataclass
class Box:
    x: float
    y: float
    w: float
    h: float


@dataclass
class Page:
    index: int
    lines_x: list[float] = field(default_factory=list)
    bubbles: list[Bubble] = field(default_factory=list)
    texts: list[Text] = field(default_factory=list)
    boxes: list[Box] = field(default_factory=list)

    @property
    def rows_y(self):
        return [ROW0_Y + r * P for r in range(ROWS)]

    @property
    def marker_rows(self):
        return list(range(0, ROWS, MARKER_EVERY))

    def markers(self):
        """(line_index, marker_row_index, x, y)"""
        ys = self.rows_y
        return [(li, k, x, ys[r]) for li, x in enumerate(self.lines_x)
                for k, r in enumerate(self.marker_rows)]


# ---- row items -----------------------------------------------------------
# Each item occupies one row of a strip. Item = (type, payload, width_mm)

def _opt_labels(sec: Section, arabic: bool):
    if sec.kind == "tf":
        return ["صح", "خطأ"] if arabic else ["True", "False"]
    return (ARABIC if arabic else list(LATIN))[: sec.options]


def _opt_pitch(sec: Section):
    return 2 * P if sec.kind == "tf" else P


def _n_opts(sec: Section):
    return 2 if sec.kind == "tf" else sec.options


def _width_for(n, pitch):
    return FIRST_BUBBLE + (n - 1) * pitch + RIGHT_PAD


def _text_w(s, size=2.7):
    return len(s) * size * 0.55


def build_items(spec: ExamSpec):
    """Turn the exam spec into a list of blocks. A block is a list of rows that
    must stay together, plus a flag telling whether it is a question group
    (which may be split, re-inserting its header)."""
    blocks = []
    if spec.id_digits:
        d = spec.id_digits
        w = _width_for(d, P)
        rows = [("id_header", "رقم الطالب / Student ID", w),
                ("id_boxes", d, w)]
        rows += [("id_digit", v, w) for v in range(10)]
        blocks.append(("fixed", rows))
    q = 1
    for sec in spec.sections:
        n, pitch = _n_opts(sec), _opt_pitch(sec)
        w = _width_for(n, pitch)
        labels = _opt_labels(sec, spec.arabic_options)
        header = ("opt_header", (labels, pitch), w)
        first = True
        for g0 in range(0, sec.count, GROUP):
            qs = [("question", (q + i, n, pitch), w)
                  for i in range(g0, min(g0 + GROUP, sec.count))]
            rows = [header] + qs
            if first and sec.title:
                rows = [("title", sec.title, w)] + rows   # title never widens a strip
            blocks.append(("group", rows, header))
            first = False
        q += sec.count
    return blocks


def flow(spec: ExamSpec):
    """Flow blocks into strips -> strips into pages."""
    strips = [[]]  # list of list of rows

    def room():
        return ROWS - len(strips[-1])

    for blk in build_items(spec):
        if blk[0] == "fixed":
            rows = blk[1]
            if len(rows) > room():
                strips.append([])
            strips[-1].extend(rows)
            continue
        rows, header = blk[1], blk[2]
        i = 0
        while i < len(rows):
            r = rows[i]
            need = 1
            if r[0] == "title":
                need = 3            # title + header + >=1 question
            elif r[0] == "opt_header":
                need = 2            # header + >=1 question
            if room() < need:
                strips.append([])
                if r[0] == "question":   # continuing a split group
                    strips[-1].append(header)
            strips[-1].append(r)
            i += 1
    strips = [s for s in strips if s]

    pages = []
    usable = PAGE_W - 2 * MARGIN_X
    cur, cur_w = [], 0.0
    for s in strips:
        w = max(it[2] for it in s)
        if cur and cur_w + w > usable:
            pages.append(cur)
            cur, cur_w = [], 0.0
        cur.append((s, w))
        cur_w += w
    if cur:
        pages.append(cur)
    return pages


def layout(spec: ExamSpec) -> list[Page]:
    out = []
    for pi, strips in enumerate(flow(spec)):
        page = Page(pi)
        total = sum(w for _, w in strips)
        x = MARGIN_X + (PAGE_W - 2 * MARGIN_X - total) / 2   # centre the lattice
        page.lines_x.append(x)
        for si, (rows, w) in enumerate(strips):
            ys = page.rows_y
            for ri, (typ, pl, _) in enumerate(rows):
                y = ys[ri]
                if typ == "title":
                    # shrink the font so the title fits the strip width
                    size = min(2.7, (w - 0.6 * P) / max(1, len(pl)) / 0.52)
                    page.texts.append(Text(x + w / 2, y, pl, size=max(1.8, size)))
                elif typ == "id_header":
                    page.texts.append(Text(x + w / 2, y, pl, size=2.4))
                elif typ == "id_boxes":
                    for d in range(pl):
                        bx = x + FIRST_BUBBLE + d * P
                        page.boxes.append(Box(bx - P / 2, y - P / 2, P, P))
                elif typ == "id_digit":
                    page.texts.append(Text(x + LABEL_RIGHT, y, str(pl), "r"))
                    d = spec.id_digits
                    for pos in range(d):
                        page.bubbles.append(Bubble("id", pos, pl, x + FIRST_BUBBLE + pos * P, y, si, ri))
                elif typ == "opt_header":
                    labels, pitch = pl
                    for j, lab in enumerate(labels):
                        page.texts.append(Text(x + FIRST_BUBBLE + j * pitch, y, lab, size=2.5))
                elif typ == "question":
                    qn, n, pitch = pl
                    page.texts.append(Text(x + LABEL_RIGHT, y, str(qn), "r"))
                    for j in range(n):
                        page.bubbles.append(Bubble("q", qn, j, x + FIRST_BUBBLE + j * pitch, y, si, ri))
            x += w
            page.lines_x.append(x)
        out.append(page)
    return out


def to_json(spec: ExamSpec, pages: list[Page]) -> str:
    return json.dumps({
        "spec": asdict(spec),
        "constants": dict(P=P, BUBBLE_R=BUBBLE_R, MARKER=MARKER, ROW0_Y=ROW0_Y,
                          ROWS=ROWS, MARKER_EVERY=MARKER_EVERY),
        "pages": [{"index": p.index, "lines_x": p.lines_x,
                   "bubbles": [asdict(b) for b in p.bubbles]} for p in pages],
    }, ensure_ascii=False, indent=1)


def demo_spec() -> ExamSpec:
    """Reproduces the user's reference sheet."""
    return ExamSpec(
        exam_id="DEMO01", title="اجراءات البحث - جميع الاقسام",
        id_digits=2,
        sections=[Section("اجراءات البحث - جميع الاقسام / Section 1", 17, "mcq", 4),
                  Section("Section 2", 17, "tf"),
                  Section("Section 3", 10, "mcq", 10)],
    )
