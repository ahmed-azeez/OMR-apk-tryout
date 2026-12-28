package com.omrgrader.app.sheet

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.omrgrader.app.data.Exam
import com.omrgrader.app.data.Repo
import java.io.File

/** Draws answer sheets into a PDF (A4). Coordinates are converted mm -> pt. */
object SheetPdf {
    private const val K = 72.0 / 25.4
    private fun f(mm: Double) = (mm * K).toFloat()

    fun write(exam: Exam, copies: Int, out: File): File {
        val pages = SheetLayout.layout(exam)
        val doc = PdfDocument()
        var n = 1
        repeat(copies.coerceIn(1, 500)) {
            for (p in pages) {
                val info = PdfDocument.PageInfo.Builder(f(Geo.PAGE_W).toInt(), f(Geo.PAGE_H).toInt(), n++).create()
                val page = doc.startPage(info)
                draw(page.canvas, exam, p, pages.size)
                doc.finishPage(page)
            }
        }
        out.outputStream().use { doc.writeTo(it) }
        doc.close()
        return out
    }

    fun draw(c: Canvas, exam: Exam, page: SheetPage, nPages: Int) {
        c.drawColor(Color.WHITE)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = f(0.28) }
        val grey = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(115, 115, 115); style = Paint.Style.STROKE; strokeWidth = f(0.3) }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; typeface = Typeface.SANS_SERIF }

        fun t(x: Double, y: Double, s: String, align: Char = 'c', size: Double = 2.7) {
            text.textSize = f(size)
            text.textAlign = when (align) { 'r' -> Paint.Align.RIGHT; 'l' -> Paint.Align.LEFT; else -> Paint.Align.CENTER }
            c.drawText(s, f(x), f(y + size * 0.36), text)
        }

        // header (everything stays above y = 36 mm, so the marker grid is unchanged and
        // sheets printed by earlier versions still scan)
        val qrSize = 22.0
        val logo = Repo.logo()
        val inst = Repo.institute.trim()
        if (logo != null) {
            val cx = f(Geo.MARGIN_X + 10); val cy = f(16.0); val r = f(10.0)
            c.save()
            c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
            c.drawBitmap(logo, null, RectF(cx - r, cy - r, cx + r, cy + r), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            c.restore()
            c.drawCircle(cx, cy, r, grey)
        }
        val hx = if (logo != null) Geo.MARGIN_X + 23 else Geo.MARGIN_X
        val hRight = Geo.PAGE_W - Geo.MARGIN_X - qrSize - 3
        val hw = hRight - hx
        var hy = 7.0
        if (inst.isNotEmpty()) {
            text.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            t(hx + hw / 2, 9.0, inst.take(70), 'c', 3.6)
            text.typeface = Typeface.SANS_SERIF
            hy = 12.5
        }
        val rh = if (inst.isNotEmpty()) 7.0 else 8.0            // three rows of the header box
        val split = hx + hw * 0.62
        // row 1: name
        c.drawRect(f(hx), f(hy), f(hRight), f(hy + rh), grey)
        t(hx + 2, hy + rh / 2, "Name / الاسم :", 'l', 3.1)
        // row 2: exam | date
        c.drawRect(f(hx), f(hy + rh), f(split), f(hy + 2 * rh), grey)
        c.drawRect(f(split), f(hy + rh), f(hRight), f(hy + 2 * rh), grey)
        t(hx + 2, hy + 1.5 * rh, "Exam / الامتحان :", 'l', 2.9)
        t(split - 2, hy + 1.5 * rh, exam.title.take(34), 'r', 2.9)
        t(split + 2, hy + 1.5 * rh, "Date / التاريخ :", 'l', 2.9)
        // row 3: department | stage (filled from the exam, or left blank for writing)
        c.drawRect(f(hx), f(hy + 2 * rh), f(split), f(hy + 3 * rh), grey)
        c.drawRect(f(split), f(hy + 2 * rh), f(hRight), f(hy + 3 * rh), grey)
        t(hx + 2, hy + 2.5 * rh, "Department / القسم :", 'l', 2.9)
        if (exam.department.isNotBlank()) t(split - 2, hy + 2.5 * rh, exam.department.take(30), 'r', 2.9)
        t(split + 2, hy + 2.5 * rh, "Stage / المرحلة :", 'l', 2.9)
        if (exam.stage.isNotBlank()) t(hRight - 2, hy + 2.5 * rh, exam.stage.take(12), 'r', 2.9)

        // QR
        val hints = mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(SheetLayout.qrPayload(exam, page.index, nPages), BarcodeFormat.QR_CODE, 0, 0, hints)
        val cell = qrSize / m.width
        val qx = Geo.PAGE_W - Geo.MARGIN_X - qrSize
        val qy = 6.5
        for (yy in 0 until m.height) for (xx in 0 until m.width) if (m.get(xx, yy))
            c.drawRect(f(qx + xx * cell), f(qy + yy * cell), f(qx + (xx + 1) * cell) + 0.05f, f(qy + (yy + 1) * cell) + 0.05f, fill)

        // markers
        val h = Geo.MARKER / 2
        for ((x, y) in page.markers()) c.drawRect(f(x - h), f(y - h), f(x + h), f(y + h), fill)
        // bubbles & boxes
        for (b in page.bubbles) c.drawCircle(f(b.x), f(b.y), f(Geo.BUBBLE_R), line)
        for (b in page.boxes) c.drawRect(f(b.x), f(b.y), f(b.x + b.w), f(b.y + b.h), line)
        for (s in page.texts) t(s.x, s.y, s.s, s.align, s.size)

        t(Geo.PAGE_W / 2, Geo.PAGE_H - 9,
            "${exam.id} · Page ${page.index + 1}/$nPages  —  Fill bubbles completely with a dark pen or pencil / ظلّل الدائرة بالكامل",
            'c', 2.4)
    }
}
