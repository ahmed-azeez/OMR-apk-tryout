package com.omrgrader.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Offline storage: plain JSON files in the app's private folder.
 *   data/exams.json, data/students.json, data/results/<examId>.json, data/images/<uid>.jpg
 * [version] changes after every write so Compose screens recompose.
 */
object Repo {
    lateinit var root: File
        private set
    var version by mutableIntStateOf(0)
        private set

    val exams = mutableListOf<Exam>()
    val students = linkedMapOf<String, Student>()
    private val results = mutableMapOf<String, MutableList<ScanRecord>>()

    var language: String = "ar"
        private set

    fun init(ctx: Context) {
        root = File(ctx.filesDir, "data").apply { mkdirs() }
        File(root, "results").mkdirs()
        File(root, "images").mkdirs()
        language = ctx.getSharedPreferences("omr", Context.MODE_PRIVATE).getString("lang", "ar") ?: "ar"
        reload()
    }

    fun setLanguage(ctx: Context, lang: String) {
        language = lang
        ctx.getSharedPreferences("omr", Context.MODE_PRIVATE).edit().putString("lang", lang).apply()
        version++
    }

    fun reload() {
        exams.clear(); students.clear(); results.clear()
        readArray(File(root, "exams.json"))?.let { a -> for (i in 0 until a.length()) exams.add(Exam.fromJson(a.getJSONObject(i))) }
        readArray(File(root, "students.json"))?.let { a ->
            for (i in 0 until a.length()) Student.fromJson(a.getJSONObject(i)).let { students[it.id] = it }
        }
        version++
    }

    private fun readArray(f: File): JSONArray? = try {
        if (f.exists()) JSONArray(f.readText()) else null
    } catch (e: Exception) { null }

    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }

    // ---- exams -----------------------------------------------------------------
    fun exam(id: String): Exam? = exams.firstOrNull { it.id == id }

    fun newExamId(): String = UUID.randomUUID().toString().replace("-", "").take(8).uppercase()

    fun saveExam(e: Exam) {
        val i = exams.indexOfFirst { it.id == e.id }
        if (i >= 0) exams[i] = e else exams.add(0, e)
        saveExams()
    }

    fun deleteExam(id: String) {
        exams.removeAll { it.id == id }
        results(id).forEach { if (it.image.isNotEmpty()) File(File(root, "images"), it.image).delete() }
        File(File(root, "results"), "$id.json").delete()
        results.remove(id)
        saveExams()
    }

    private fun saveExams() {
        writeAtomic(File(root, "exams.json"), JSONArray().apply { exams.forEach { put(it.toJson()) } }.toString())
        version++
    }

    // ---- students --------------------------------------------------------------
    fun student(id: String): Student? = students[id] ?: students[id.trimStart('0')]
        ?: students.values.firstOrNull { it.id.trimStart('0') == id.trimStart('0') && id.isNotEmpty() }

    fun replaceStudents(list: List<Student>, merge: Boolean) {
        if (!merge) students.clear()
        list.forEach { students[it.id] = it }
        saveStudents()
    }

    fun clearStudents() { students.clear(); saveStudents() }

    private fun saveStudents() {
        writeAtomic(File(root, "students.json"), JSONArray().apply { students.values.forEach { put(it.toJson()) } }.toString())
        version++
    }

    // ---- results ---------------------------------------------------------------
    fun results(examId: String): MutableList<ScanRecord> = results.getOrPut(examId) {
        val list = mutableListOf<ScanRecord>()
        readArray(File(File(root, "results"), "$examId.json"))?.let { a ->
            for (i in 0 until a.length()) list.add(ScanRecord.fromJson(a.getJSONObject(i)))
        }
        list
    }

    fun saveRecord(examId: String, r: ScanRecord) {
        val list = results(examId)
        val i = list.indexOfFirst { it.uid == r.uid }
        if (i >= 0) list[i] = r else list.add(0, r)
        saveResults(examId)
    }

    fun deleteRecord(examId: String, uid: String) {
        val list = results(examId)
        list.firstOrNull { it.uid == uid }?.let { if (it.image.isNotEmpty()) File(File(root, "images"), it.image).delete() }
        list.removeAll { it.uid == uid }
        saveResults(examId)
    }

    private fun saveResults(examId: String) {
        writeAtomic(File(File(root, "results"), "$examId.json"),
            JSONArray().apply { results(examId).forEach { put(it.toJson()) } }.toString())
        version++
    }

    fun imageFile(name: String) = File(File(root, "images"), name)

    fun settingsJson(): JSONObject = JSONObject().put("lang", language)
}
