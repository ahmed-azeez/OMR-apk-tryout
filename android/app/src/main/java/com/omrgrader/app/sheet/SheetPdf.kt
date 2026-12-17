package com.omrgrader.app.sheet

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.omrgrader.app.data.Exam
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

        // header
        val qrSize = 22.0
        val hx = Geo.MARGIN_X
        val hy = 8.0
        val hw = Geo.PAGE_W - 2 * Geo.MARGIN_X - qrSize - 3
        c.drawRect(f(hx), f(hy), f(hx + hw), f(hy + 9), grey)
        c.drawRect(f(hx), f(hy + 9), f(hx + hw * 0.68), f(hy + 18), grey)
        c.drawRect(f(hx + hw * 0.68), f(hy + 9), f(hx + hw), f(hy + 18), grey)
        t(hx + 2, hy + 4.5, "Name / الاسم :", 'l', 3.2)
        t(hx + 2, hy + 13.5, "Exam / الامتحان :", 'l', 3.0)
        t(hx + hw * 0.68 - 2, hy + 13.5, exam.title.take(40), 'r', 3.0)
        t(hx + hw * 0.68 + 2, hy + 13.5, "Date / التاريخ :", 'l', 3.0)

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

        t(Geo.PAGE_W / 2, Geo.PAGE_H - 12,
            "${exam.id} · Page ${page.index + 1}/$nPages  —  Fill bubbles completely with a dark pen or pencil / ظلّل الدائرة بالكامل",
            'c', 2.4)
    }
}
