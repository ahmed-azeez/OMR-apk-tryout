package com.omrgrader.app.io

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.omrgrader.app.data.Exam
import com.omrgrader.app.data.Repo
import com.omrgrader.app.data.Student
import com.omrgrader.app.grade.Grader
import com.omrgrader.app.grade.ItemAnalysis
import com.omrgrader.app.ui.L
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object Exports {
    private fun safe(s: String) = s.replace(Regex("[^\\p{L}\\p{N} _.-]"), "").trim().ifEmpty { "exam" }.take(40)

    fun uriFor(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    fun share(ctx: Context, f: File, mime: String, title: String = "") {
        val uri = uriFor(ctx, f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            if (title.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, title.ifEmpty { f.name }))
    }

    fun open(ctx: Context, f: File, mime: String) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriFor(ctx, f), mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { ctx.startActivity(view) } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, L.t("noViewer"), Toast.LENGTH_LONG).show()
            share(ctx, f, mime)
        }
    }

    fun shareText(ctx: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        ctx.startActivity(Intent.createChooser(send, ""))
    }

    private fun r2(x: Double): Double = if (x.isNaN()) Double.NaN else Math.round(x * 1000) / 1000.0

    /** Results + item analysis workbook. */
    fun examWorkbook(ctx: Context, e: Exam): File {
        val recs = Repo.results(e.id)
        val ar = Repo.language == "ar"
        val n = e.totalQuestions
        val head = mutableListOf<Any?>(L.t("studentId"), L.t("name"), L.t("dept"), L.t("stage"), L.t("group"),
            L.t("score"), L.t("max"), "%", L.t("correct"), L.t("wrong"), L.t("blank"), L.t("needsReview"))
        for (q in 1..n) head.add("Q$q")
        val rows = mutableListOf<List<Any?>>(head)
        val keyRow = mutableListOf<Any?>(L.t("answerKey"), "", "", "", "", "", "", "", "", "", "", "")
        for (q in 1..n) keyRow.add(when (e.qStatus[q]) {
            "cancel" -> L.t("cancelled"); "bonus" -> L.t("bonus")
            else -> e.key[q].orEmpty().joinToString("/") { e.optionLabels(q).getOrElse(it) { "?" } }
        })
        rows.add(keyRow)
        for (r in recs.sortedBy { it.studentId }) {
            val g = Grader.grade(e, r)
            val s = Repo.student(r.studentId)
            val row = mutableListOf<Any?>(r.studentId, s?.name ?: "", s?.dept ?: "", s?.stage ?: "", s?.group ?: "",
                g.score, g.max, r2(g.percent), g.correct, g.wrong, g.blank, r.needsReview)
            for (q in 1..n) {
                val a = r.answers[q].orEmpty()
                row.add(a.joinToString("+") { e.optionLabels(q).getOrElse(it) { "?" } })
            }
            rows.add(row)
        }
        val sheets = mutableListOf(Xlsx.Sheet(L.t("results"), rows, ar))

        ItemAnalysis.run(e, recs)?.let { a ->
            val sum = listOf(
                listOf<Any?>(L.t("statistic"), L.t("value")),
                listOf(L.t("students"), a.n), listOf(L.t("itemsAnalysed"), a.k),
                listOf(L.t("mean"), r2(a.mean)), listOf("SD", r2(a.sd)), listOf(L.t("median"), r2(a.median)),
                listOf("Min", a.min), listOf("Max", a.max), listOf(L.t("maxScore"), a.maxScore),
                listOf("KR-20", r2(a.kr20)), listOf("SEM (raw)", r2(a.sem)),
            )
            sheets.add(Xlsx.Sheet(L.t("summary"), sum, ar))
            val maxOpt = a.items.maxOfOrNull { it.optionAll.size } ?: 0
            val ih = mutableListOf<Any?>("Q", L.t("key"), L.t("difficulty") + " (p)", L.t("discrimination") + " (D)",
                "r(pb) corrected", L.t("alphaIfDeleted"), L.t("blank"), L.t("multiple"))
            for (o in 0 until maxOpt) ih.add("${Exam.LATIN[o]} %")
            ih.add(L.t("flags"))
            val irows = mutableListOf<List<Any?>>(ih)
            for (it in a.items) {
                val row = mutableListOf<Any?>(it.q, e.key[it.q].orEmpty().joinToString("/") { o -> e.optionLabels(it.q).getOrElse(o) { "?" } },
                    r2(it.p), r2(it.d), r2(it.rpb), r2(it.alphaIfDeleted), r2(it.blank), r2(it.multi))
                for (o in 0 until maxOpt) row.add(if (o < it.optionAll.size) r2(it.optionAll[o] * 100) else null)
                row.add(it.flags.joinToString("; ") { f -> L.t("flag_$f") })
                irows.add(row)
            }
            sheets.add(Xlsx.Sheet(L.t("itemAnalysis"), irows, ar))
        }
        val f = File(ctx.cacheDir, "${safe(e.title)}_results.xlsx")
        FileOutputStream(f).use { Xlsx.write(sheets, it) }
        return f
    }

    fun studentTemplate(ctx: Context): File {
        val f = File(ctx.cacheDir, "students_template.xlsx")
        FileOutputStream(f).use {
            Xlsx.write(listOf(Xlsx.Sheet("Students", listOf(
                listOf("ID", "Name", "Department", "Stage", "Group"),
                listOf("1001", "Student name", "Nursing", "1", "A"),
            ))), it)
        }
        return f
    }

    /** Detect columns by header (English or Arabic); fall back to ID, Name, Dept, Stage, Group order. */
    fun parseStudents(rows: List<List<String>>): List<Student> {
        if (rows.isEmpty()) return emptyList()
        val h = rows[0].map { it.trim().lowercase() }
        fun find(vararg keys: String) = h.indexOfFirst { c -> keys.any { k -> c.contains(k) } }
        var iId = find("id", "رقم", "الرقم", "roll", "number")
        var iName = find("name", "اسم", "الاسم")
        var iDept = find("dep", "قسم", "القسم")
        var iStage = find("stage", "year", "مرحلة", "المرحلة")
        var iGroup = find("group", "section", "شعبة", "الشعبة", "مجموعة", "المجموعة", "كروب")
        val hasHeader = iId >= 0 || iName >= 0
        if (!hasHeader) { iId = 0; iName = 1; iDept = 2; iStage = 3; iGroup = 4 }
        val data = if (hasHeader) rows.drop(1) else rows
        return data.mapNotNull { r ->
            fun g(i: Int) = if (i >= 0 && i < r.size) r[i].trim() else ""
            val id = g(iId).removeSuffix(".0")
            if (id.isEmpty()) null else Student(id, g(iName), g(iDept), g(iStage), g(iGroup))
        }
    }

    // ---- backup ---------------------------------------------------------------
    fun backup(ctx: Context): File {
        val f = File(ctx.cacheDir, "OMRGrader_backup_${System.currentTimeMillis() / 1000}.zip")
        ZipOutputStream(FileOutputStream(f)).use { z ->
            Repo.root.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { file ->
                z.putNextEntry(ZipEntry(file.relativeTo(Repo.root).path))
                file.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        return f
    }

    fun restore(ctx: Context, uri: Uri): Boolean {
        val tmp = File(ctx.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        var ok = false
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    val out = File(tmp, e.name)
                    if (!out.canonicalPath.startsWith(tmp.canonicalPath)) return false   // zip-slip guard
                    if (!e.isDirectory) { out.parentFile?.mkdirs(); out.outputStream().use { z.copyTo(it) } }
                    if (e.name == "exams.json") ok = true
                    e = z.nextEntry
                }
            }
        }
        if (!ok) return false
        Repo.root.deleteRecursively()
        tmp.copyRecursively(Repo.root, overwrite = true)
        File(Repo.root, "results").mkdirs(); File(Repo.root, "images").mkdirs()
        Repo.reload()
        return true
    }
}
