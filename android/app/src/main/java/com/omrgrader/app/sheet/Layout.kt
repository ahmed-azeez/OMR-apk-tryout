package com.omrgrader.app.sheet

import com.omrgrader.app.data.Exam
import com.omrgrader.app.data.Section

/**
 * Answer-sheet layout engine: a 1:1 port of prototype/layout.py
 * (see docs/SHEET_SPEC.md). All units are millimetres on A4.
 */
object Geo {
    const val PAGE_W = 210.0
    const val PAGE_H = 297.0
    const val MARGIN_X = 10.0
    const val P = 5.3
    const val BUBBLE_R = 2.0
    const val MARKER = 3.2
    const val ROW0_Y = 40.0
    const val ROWS = 46
    const val MARKER_EVERY = 5
    const val LABEL_RIGHT = 2.4 * P
    const val FIRST_BUBBLE = 3.15 * P
    const val RIGHT_PAD = 1.1 * P
    const val GROUP = 5

    fun rowY(r: Int) = ROW0_Y + r * P
    val markerRows: List<Int> = (0 until ROWS step MARKER_EVERY).toList()
}

data class Bubble(val kind: Char, val key: Int, val opt: Int, val x: Double, val y: Double, val strip: Int, val row: Int)
data class SheetText(val x: Double, val y: Double, val s: String, val align: Char = 'c', val size: Double = 2.7)
data class SheetBox(val x: Double, val y: Double, val w: Double, val h: Double)

class SheetPage(val index: Int) {
    val linesX = mutableListOf<Double>()
    val bubbles = mutableListOf<Bubble>()
    val texts = mutableListOf<SheetText>()
    val boxes = mutableListOf<SheetBox>()

    /** markers in (line, markerRowIndex) order: index = line * nBands + k */
    fun markers(): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        for (x in linesX) for (r in Geo.markerRows) out.add(x to Geo.rowY(r))
        return out
    }

    /** Questions that appear on this page. */
    val questions: Set<Int> get() = bubbles.filter { it.kind == 'q' }.map { it.key }.toSet()
}

private sealed class Row(val width: Double) {
    class Title(val text: String, w: Double) : Row(w)
    class IdHeader(w: Double) : Row(w)
    class IdBoxes(val digits: Int, w: Double) : Row(w)
    class IdDigit(val value: Int, val digits: Int, w: Double) : Row(w)
    class OptHeader(val labels: List<String>, val pitch: Double, w: Double) : Row(w)
    class Question(val q: Int, val n: Int, val pitch: Double, w: Double) : Row(w)
}

private class Block(val rows: List<Row>, val fixed: Boolean, val header: Row.OptHeader? = null)

object SheetLayout {
    private fun widthFor(n: Int, pitch: Double) = Geo.FIRST_BUBBLE + (n - 1) * pitch + Geo.RIGHT_PAD

    private fun pitchOf(s: Section) = if (s.kind == "tf") 2 * Geo.P else Geo.P

    private fun labels(s: Section, arabic: Boolean): List<String> =
        if (s.kind == "tf") (if (arabic) listOf("صح", "خطأ") else listOf("True", "False"))
        else (if (arabic) Exam.ARABIC else Exam.LATIN).take(s.options)

    private fun blocks(exam: Exam): List<Block> {
        val out = mutableListOf<Block>()
        if (exam.idDigits > 0) {
            val d = exam.idDigits
            val w = widthFor(d, Geo.P)
            val rows = mutableListOf<Row>(Row.IdHeader(w), Row.IdBoxes(d, w))
            for (v in 0..9) rows.add(Row.IdDigit(v, d, w))
            out.add(Block(rows, true))
        }
        var q = 1
        for (s in exam.sections) {
            val n = s.nOptions
            val pitch = pitchOf(s)
            val w = widthFor(n, pitch)
            val header = Row.OptHeader(labels(s, exam.arabicOptions), pitch, w)
            var first = true
            var g0 = 0
            while (g0 < s.count) {
                val rows = mutableListOf<Row>()
                if (first) {
                    if (s.title.isNotBlank()) rows.add(Row.Title(s.title, w))
                    if (s.isOptional) rows.add(Row.Title(s.attemptLine(), w))   // "Answer any 20 of 22"
                }
                rows.add(header)
                for (i in g0 until minOf(g0 + Geo.GROUP, s.count)) rows.add(Row.Question(q + i, n, pitch, w))
                out.add(Block(rows, false, header))
                first = false
                g0 += Geo.GROUP
            }
            q += s.count
        }
        return out
    }

    fun layout(exam: Exam): List<SheetPage> {
        // 1. flow rows into strips
        val strips = mutableListOf(mutableListOf<Row>())
        fun room() = Geo.ROWS - strips.last().size
        for (b in blocks(exam)) {
            if (b.fixed) {
                if (b.rows.size > room()) strips.add(mutableListOf())
                strips.last().addAll(b.rows)
                continue
            }
            for (r in b.rows) {
                val need = when (r) { is Row.Title -> 4; is Row.OptHeader -> 2; else -> 1 }
                if (room() < need) {
                    strips.add(mutableListOf())
                    if (r is Row.Question && b.header != null) strips.last().add(b.header)
                }
                strips.last().add(r)
            }
        }
        val nonEmpty = strips.filter { it.isNotEmpty() }

        // 2. strips into pages
        val usable = Geo.PAGE_W - 2 * Geo.MARGIN_X
        val pages = mutableListOf<MutableList<Pair<List<Row>, Double>>>()
        var cur = mutableListOf<Pair<List<Row>, Double>>()
        var curW = 0.0
        for (s in nonEmpty) {
            val w = s.maxOf { it.width }
            if (cur.isNotEmpty() && curW + w > usable) {
                pages.add(cur); cur = mutableListOf(); curW = 0.0
            }
            cur.add(s to w); curW += w
        }
        if (cur.isNotEmpty()) pages.add(cur)

        // 3. geometry
        return pages.mapIndexed { pi, strs ->
            val page = SheetPage(pi)
            val total = strs.sumOf { it.second }
            var x = Geo.MARGIN_X + (usable - total) / 2
            page.linesX.add(x)
            strs.forEachIndexed { si, (rows, w) ->
                rows.forEachIndexed { ri, r ->
                    val y = Geo.rowY(ri)
                    when (r) {
                        is Row.Title -> {
                            val size = ((w - 0.6 * Geo.P) / maxOf(1, r.text.length) / 0.52).coerceIn(1.8, 2.7)
                            page.texts.add(SheetText(x + w / 2, y, r.text, 'c', size))
                        }
                        is Row.IdHeader -> page.texts.add(SheetText(x + w / 2, y, "رقم الطالب / Student ID", 'c', 2.4))
                        is Row.IdBoxes -> for (d in 0 until r.digits) {
                            val bx = x + Geo.FIRST_BUBBLE + d * Geo.P
                            page.boxes.add(SheetBox(bx - Geo.P / 2, y - Geo.P / 2, Geo.P, Geo.P))
                        }
                        is Row.IdDigit -> {
                            page.texts.add(SheetText(x + Geo.LABEL_RIGHT, y, r.value.toString(), 'r'))
                            for (pos in 0 until r.digits)
                                page.bubbles.add(Bubble('i', pos, r.value, x + Geo.FIRST_BUBBLE + pos * Geo.P, y, si, ri))
                        }
                        is Row.OptHeader -> r.labels.forEachIndexed { j, lab ->
                            page.texts.add(SheetText(x + Geo.FIRST_BUBBLE + j * r.pitch, y, lab, 'c', 2.5))
                        }
                        is Row.Question -> {
                            page.texts.add(SheetText(x + Geo.LABEL_RIGHT, y, r.q.toString(), 'r'))
                            for (j in 0 until r.n)
                                page.bubbles.add(Bubble('q', r.q, j, x + Geo.FIRST_BUBBLE + j * r.pitch, y, si, ri))
                        }
                    }
                }
                x += w
                page.linesX.add(x)
            }
            page
        }
    }

    fun qrPayload(exam: Exam, page: Int, nPages: Int) = "OMRG|1|${exam.id}|${page + 1}/$nPages|A"

    /** returns (examId, pageIndex) or null */
    fun parseQr(s: String): Pair<String, Int>? {
        val p = s.split("|")
        if (p.size < 4 || p[0] != "OMRG") return null
        val page = p[3].substringBefore("/").toIntOrNull() ?: return null
        return p[2] to (page - 1)
    }
}
