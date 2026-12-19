package com.omrgrader.app.grade

import com.omrgrader.app.data.Exam
import com.omrgrader.app.data.ScanRecord
import kotlin.math.max
import kotlin.math.sqrt

data class Grade(
    val score: Double,
    val max: Double,
    val correct: Int,
    val wrong: Int,
    val blank: Int,
    /** per question: 1 correct, 0 wrong (incl. multiple), -1 blank; cancelled questions absent */
    val perQ: Map<Int, Int>,
) {
    val percent: Double get() = if (max > 0) 100.0 * score / max else 0.0
}

object Grader {
    /** per-question code: 1 correct, 0 wrong (incl. multiple), -1 blank, -2 answered but not counted (beyond "answer any N") */
    const val NOT_COUNTED = -2

    fun grade(e: Exam, r: ScanRecord): Grade {
        var score = 0.0; var c = 0; var w = 0; var b = 0
        val per = sortedMapOf<Int, Int>()
        for ((s, range) in e.sectionRanges()) {
            // outcome of every active question in this section: (q, code, points)
            val out = mutableListOf<Triple<Int, Int, Double>>()
            for (q in range) {
                val st = e.qStatus[q]
                if (st == "cancel") continue
                val ans = r.answers[q].orEmpty()
                val key = e.key[q].orEmpty()
                out.add(when {
                    st == "bonus" -> Triple(q, 1, s.marks)
                    ans.isEmpty() -> Triple(q, -1, 0.0)
                    ans.size == 1 && ans[0] in key -> Triple(q, 1, s.marks)
                    else -> Triple(q, 0, -e.negative)
                })
            }
            val limit = s.attempt
            if (limit in 1 until out.size) {
                // "answer any N": count N answered questions, by order or the best ones
                val answered = out.filter { it.second != -1 }
                val chosen = (if (s.pick == "best") answered.sortedByDescending { it.third } else answered)
                    .take(limit).map { it.first }.toSet()
                for ((q, code, pts) in out) when {
                    q in chosen -> { per[q] = code; score += pts; if (code == 1) c++ else w++ }
                    code == -1 -> per[q] = -1
                    else -> per[q] = NOT_COUNTED
                }
                b += maxOf(0, limit - answered.size)      // only genuinely missing answers count as blank
            } else {
                for ((q, code, pts) in out) {
                    per[q] = code; score += pts
                    when (code) { 1 -> c++; 0 -> w++; else -> b++ }
                }
            }
        }
        return Grade(max(0.0, score), e.maxScore(), c, w, b, per)
    }
}

data class ItemStat(
    val q: Int,
    val p: Double,              // difficulty (proportion correct)
    val d: Double,              // discrimination index, upper vs lower 27 %
    val rpb: Double,            // corrected point-biserial (item vs rest score)
    val alphaIfDeleted: Double,
    val optionAll: List<Double>,   // proportion choosing each option (all)
    val optionUpper: List<Double>,
    val optionLower: List<Double>,
    val blank: Double,
    val multi: Double,
    val flags: List<String>,       // flag codes, translated in UI
)

data class AnalysisResult(
    val n: Int,
    val k: Int,
    val mean: Double,
    val sd: Double,
    val min: Double,
    val max: Double,
    val median: Double,
    val kr20: Double,
    val sem: Double,
    val maxScore: Double,
    val items: List<ItemStat>,
    val scores: List<Double>,
)

/**
 * Classical test theory item analysis on dichotomous (0/1) item scores.
 * Blank and multiple answers are scored 0. Cancelled and bonus questions are excluded.
 */
object ItemAnalysis {
    private fun kr20(items: List<IntArray>, nPersons: Int): Double {
        val k = items.size
        if (k < 2 || nPersons < 2) return Double.NaN
        val tot = DoubleArray(nPersons)
        var spq = 0.0
        for (it in items) {
            var s = 0
            for (i in 0 until nPersons) { tot[i] += it[i].toDouble(); s += it[i] }
            val p = s.toDouble() / nPersons
            spq += p * (1 - p)
        }
        val m = tot.average()
        val v = tot.sumOf { (it - m) * (it - m) } / nPersons
        return if (v <= 0) Double.NaN else k.toDouble() / (k - 1) * (1 - spq / v)
    }

    private fun corr(a: DoubleArray, b: DoubleArray): Double {
        val n = a.size
        if (n < 3) return Double.NaN
        val ma = a.average(); val mb = b.average()
        var sab = 0.0; var saa = 0.0; var sbb = 0.0
        for (i in 0 until n) {
            sab += (a[i] - ma) * (b[i] - mb); saa += (a[i] - ma) * (a[i] - ma); sbb += (b[i] - mb) * (b[i] - mb)
        }
        return if (saa <= 0 || sbb <= 0) Double.NaN else sab / sqrt(saa * sbb)
    }

    fun run(e: Exam, records: List<ScanRecord>): AnalysisResult? {
        val recs = records
        val n = recs.size
        if (n == 0) return null
        val qs = (1..e.totalQuestions).filter { e.qStatus[it] == null && e.key[it].orEmpty().isNotEmpty() }
        val x = qs.map { q ->
            IntArray(n) { i ->
                val a = recs[i].answers[q].orEmpty()
                if (a.size == 1 && a[0] in e.key[q].orEmpty()) 1 else 0
            }
        }
        val scores = recs.map { Grader.grade(e, it).score }
        val total = DoubleArray(n) { i -> x.sumOf { it[i] }.toDouble() }
        // upper / lower 27 % by raw number correct
        val order = (0 until n).sortedByDescending { total[it] }
        val g = max(1, Math.round(0.27 * n).toInt())
        val upper = order.take(g).toSet()
        val lower = order.takeLast(g).toSet()
        val alpha = kr20(x, n)

        val items = qs.mapIndexed { j, q ->
            val col = x[j]
            val p = col.sum().toDouble() / n
            val pu = upper.count { col[it] == 1 }.toDouble() / upper.size
            val pl = lower.count { col[it] == 1 }.toDouble() / lower.size
            val rest = DoubleArray(n) { total[it] - col[it] }
            val rpb = corr(DoubleArray(n) { col[it].toDouble() }, rest)
            val aid = if (x.size > 2) kr20(x.filterIndexed { i, _ -> i != j }, n) else Double.NaN
            val nOpt = e.sectionOf(q).nOptions
            fun share(set: Collection<Int>, o: Int) =
                if (set.isEmpty()) 0.0 else set.count { recs[it].answers[q].orEmpty() == listOf(o) }.toDouble() / set.size
            val all = (0 until n).toList()
            val oa = List(nOpt) { share(all, it) }
            val ou = List(nOpt) { share(upper, it) }
            val ol = List(nOpt) { share(lower, it) }
            val blank = recs.count { it.answers[q].isNullOrEmpty() }.toDouble() / n
            val multi = recs.count { it.answers[q].orEmpty().size > 1 }.toDouble() / n
            val flags = mutableListOf<String>()
            if (p < 0.20) flags.add("hard")
            if (p > 0.90) flags.add("easy")
            if (!rpb.isNaN() && rpb < 0) flags.add("negative")
            else if (!rpb.isNaN() && rpb < 0.20) flags.add("poor")
            if (!aid.isNaN() && !alpha.isNaN() && aid > alpha + 0.01) flags.add("alpha")
            val key = e.key[q].orEmpty()
            for (o in 0 until nOpt) if (o !in key) {
                if (oa[o] < 0.05 && n >= 20) { flags.add("nonfunctional"); break }
            }
            for (o in 0 until nOpt) if (o !in key && ou[o] > ol[o] + 0.05) { flags.add("distractor"); break }
            ItemStat(q, p, pu - pl, rpb, aid, oa, ou, ol, blank, multi, flags)
        }
        val sorted = scores.sorted()
        val mean = scores.average()
        val sd = sqrt(scores.sumOf { (it - mean) * (it - mean) } / max(1, n - 1))
        val med = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
        val rawSd = run {
            val m = total.average(); sqrt(total.sumOf { (it - m) * (it - m) } / max(1, n - 1))
        }
        val sem = if (alpha.isNaN()) Double.NaN else rawSd * sqrt(max(0.0, 1 - alpha))
        return AnalysisResult(n, qs.size, mean, sd, sorted.first(), sorted.last(), med, alpha, sem, e.maxScore(), items, scores)
    }
}
