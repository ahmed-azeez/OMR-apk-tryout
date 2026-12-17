"""Render answer sheets to PDF/PNG (prototype; the app uses Android PdfDocument)."""
import re
import cairocffi as cairo
import qrcode
import arabic_reshaper
from bidi.algorithm import get_display
from layout import (PAGE_W, PAGE_H, MARGIN_X, BUBBLE_R, MARKER, Page, ExamSpec)

AR = re.compile(r"[\u0600-\u06FF]")
FONT = "DejaVu Sans"


def shape(s: str) -> str:
    return get_display(arabic_reshaper.reshape(s)) if AR.search(s) else s


def qr_payload(spec: ExamSpec, page: Page, n_pages: int) -> str:
    return f"OMRG|1|{spec.exam_id}|{page.index + 1}/{n_pages}|{spec.version}"


def draw_page(ctx, spec: ExamSpec, page: Page, n_pages: int):
    ctx.set_source_rgb(1, 1, 1); ctx.paint(); ctx.set_source_rgb(0, 0, 0)
    ctx.select_font_face(FONT)

    def text(x, y, s, align="c", size=2.7):
        s = shape(s)
        ctx.set_font_size(size)
        xb, yb, tw, th, *_ = ctx.text_extents(s)
        dx = {"c": -tw / 2 - xb, "r": -tw - xb, "l": -xb}[align]
        ctx.move_to(x + dx, y + size * 0.36)
        ctx.show_text(s)

    # header box: Name / Exam / Date  + QR at right
    qr_size = 22.0
    hx, hy, hw = MARGIN_X, 8.0, PAGE_W - 2 * MARGIN_X - qr_size - 3
    ctx.set_line_width(0.3); ctx.set_source_rgb(0.45, 0.45, 0.45)
    ctx.rectangle(hx, hy, hw, 9); ctx.rectangle(hx, hy + 9, hw * 0.68, 9)
    ctx.rectangle(hx + hw * 0.68, hy + 9, hw * 0.32, 9); ctx.stroke()
    ctx.set_source_rgb(0, 0, 0)
    text(hx + 2, hy + 4.5, "Name / الاسم :", "l", 3.2)
    text(hx + 2, hy + 13.5, "Exam / الامتحان :", "l", 3.0)
    text(hx + hw * 0.68 - 2, hy + 13.5, spec.title, "r", 3.0)
    text(hx + hw * 0.68 + 2, hy + 13.5, "Date / التاريخ :", "l", 3.0)

    q = qrcode.QRCode(border=0, error_correction=qrcode.constants.ERROR_CORRECT_M)
    q.add_data(qr_payload(spec, page, n_pages)); q.make()
    m = q.get_matrix(); cell = qr_size / len(m)
    qx, qy = PAGE_W - MARGIN_X - qr_size, 6.5
    for r, row in enumerate(m):
        for c, v in enumerate(row):
            if v:
                ctx.rectangle(qx + c * cell, qy + r * cell, cell + 0.01, cell + 0.01)
    ctx.fill()

    # markers
    for _, _, x, y in page.markers():
        ctx.rectangle(x - MARKER / 2, y - MARKER / 2, MARKER, MARKER)
    ctx.fill()

    # bubbles
    ctx.set_line_width(0.28)
    for b in page.bubbles:
        ctx.new_sub_path(); ctx.arc(b.x, b.y, BUBBLE_R, 0, 6.2832)
    ctx.stroke()
    for bx in page.boxes:
        ctx.rectangle(bx.x, bx.y, bx.w, bx.h)
    ctx.stroke()
    for t in page.texts:
        text(t.x, t.y, t.s, t.align, t.size)

    text(PAGE_W / 2, PAGE_H - 12,
         f"{spec.exam_id} · Version {spec.version} · Page {page.index + 1}/{n_pages}  —  "
         "Fill bubbles completely with a dark pen or pencil / ظلّل الدائرة بالكامل", "c", 2.4)


def render_pdf(spec, pages, path):
    pt = 72 / 25.4
    surf = cairo.PDFSurface(path, PAGE_W * pt, PAGE_H * pt)
    ctx = cairo.Context(surf); ctx.scale(pt, pt)
    for p in pages:
        draw_page(ctx, spec, p, len(pages)); ctx.show_page()
    surf.finish()


def render_png(spec, page, n_pages, path, px_per_mm=8.0):
    w, h = int(PAGE_W * px_per_mm), int(PAGE_H * px_per_mm)
    surf = cairo.ImageSurface(cairo.FORMAT_RGB24, w, h)
    ctx = cairo.Context(surf); ctx.scale(px_per_mm, px_per_mm)
    draw_page(ctx, spec, page, n_pages)
    surf.write_to_png(path)
    return w, h
