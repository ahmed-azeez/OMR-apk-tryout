package com.omrgrader.app.data

import org.json.JSONArray
import org.json.JSONObject

/** One block of consecutive questions with the same format. */
data class Section(
    var title: String = "",
    var count: Int = 10,
    var kind: String = "mcq",      // "mcq" | "tf"
    var options: Int = 4,          // 2..20 for mcq (matching questions need many)
    var marks: Double = 1.0,
    /** "answer any N of these": 0 = all questions are required */
    var attempt: Int = 0,
    /** which answers count when a student answers more than [attempt]: "first" | "best" */
    var pick: String = "first",
) {
    val nOptions: Int get() = if (kind == "tf") 2 else options
    val isOptional: Boolean get() = attempt in 1 until count

    /** Line printed on the sheet, e.g. "Answer any 20 of 22 / أجب عن 20 من 22" */
    fun attemptLine(): String = if (isOptional) "Answer any $attempt of $count / أجب عن $attempt من $count" else ""

    fun toJson() = JSONObject().put("title", title).put("count", count).put("kind", kind)
        .put("options", options).put("marks", marks).put("attempt", attempt).put("pick", pick)

    companion object {
        fun fromJson(o: JSONObject) = Section(
            o.optString("title"), o.optInt("count", 10), o.optString("kind", "mcq"),
            o.optInt("options", 4), o.optDouble("marks", 1.0),
            o.optInt("attempt", 0), o.optString("pick", "first")
        )
    }
}

data class Exam(
    val id: String,
    var title: String = "",
    var idDigits: Int = 4,
    var arabicOptions: Boolean = false,
    var negative: Double = 0.0,              // marks deducted per wrong answer
    var department: String = "",             // printed on the answer sheet
    var stage: String = "",
    var sections: MutableList<Section> = mutableListOf(Section()),
    var key: MutableMap<Int, List<Int>> = mutableMapOf(),   // question -> accepted options
    var qStatus: MutableMap<Int, String> = mutableMapOf(),  // question -> "bonus" | "cancel"
    var created: Long = System.currentTimeMillis(),
) {
    val totalQuestions: Int get() = sections.sumOf { it.count }

    fun sectionOf(q: Int): Section {
        var start = 1
        for (s in sections) {
            if (q < start + s.count) return s
            start += s.count
        }
        return sections.last()
    }

    fun optionLabels(q: Int): List<String> {
        val s = sectionOf(q)
        return if (s.kind == "tf") (if (arabicOptions) listOf("صح", "خطأ") else listOf("T", "F"))
        else (if (arabicOptions) ARABIC else LATIN).take(s.options)
    }

    /** Each section with the question numbers it covers. */
    fun sectionRanges(): List<Pair<Section, IntRange>> {
        var start = 1
        return sections.map { s -> (s to (start until start + s.count)).also { start += s.count } }
    }

    fun maxScore(): Double {
        var m = 0.0
        for ((s, range) in sectionRanges()) {
            val active = range.count { qStatus[it] != "cancel" }
            val counted = if (s.attempt in 1 until active) s.attempt else active
            m += counted * s.marks
        }
        return m
    }

    val hasOptional: Boolean get() = sections.any { it.isOptional }

    fun toJson(): JSONObject {
        val o = JSONObject().put("id", id).put("title", title).put("idDigits", idDigits)
            .put("arabicOptions", arabicOptions).put("negative", negative).put("created", created)
            .put("department", department).put("stage", stage)
        o.put("sections", JSONArray().apply { sections.forEach { put(it.toJson()) } })
        o.put("key", JSONObject().apply { key.forEach { (q, v) -> put(q.toString(), JSONArray(v)) } })
        o.put("qStatus", JSONObject().apply { qStatus.forEach { (q, v) -> put(q.toString(), v) } })
        return o
    }

    companion object {
        val LATIN = listOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P", "Q", "R", "S", "T")
        val ARABIC = listOf("أ", "ب", "ج", "د", "هـ", "و", "ز", "ح", "ط", "ي", "ك", "ل", "م", "ن", "س", "ع", "ف", "ص", "ق", "ر")

        fun fromJson(o: JSONObject): Exam {
            val e = Exam(
                o.getString("id"), o.optString("title"), o.optInt("idDigits", 4),
                o.optBoolean("arabicOptions"), o.optDouble("negative", 0.0),
                department = o.optString("department"), stage = o.optString("stage"),
                created = o.optLong("created", System.currentTimeMillis())
            )
            val sa = o.optJSONArray("sections")
            e.sections = MutableList(sa?.length() ?: 0) { Section.fromJson(sa!!.getJSONObject(it)) }
            if (e.sections.isEmpty()) e.sections.add(Section())
            o.optJSONObject("key")?.let { k ->
                k.keys().forEach { q -> e.key[q.toInt()] = k.getJSONArray(q).toIntList() }
            }
            o.optJSONObject("qStatus")?.let { k ->
                k.keys().forEach { q -> e.qStatus[q.toInt()] = k.getString(q) }
            }
            return e
        }
    }
}

data class Student(
    val id: String,
    var name: String = "",
    var dept: String = "",
    var stage: String = "",
    var group: String = "",
) {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("dept", dept)
        .put("stage", stage).put("group", group)

    companion object {
        fun fromJson(o: JSONObject) = Student(
            o.getString("id"), o.optString("name"), o.optString("dept"),
            o.optString("stage"), o.optString("group")
        )
    }
}

/** A graded answer sheet. */
data class ScanRecord(
    val uid: String,
    var studentId: String,
    val answers: MutableMap<Int, List<Int>>,
    val status: MutableMap<Int, String>,     // ok | blank | multi | review
    val time: Long = System.currentTimeMillis(),
    var image: String = "",                  // file name in images/
) {
    val needsReview: Int get() = status.values.count { it == "review" }

    fun toJson(): JSONObject {
        val o = JSONObject().put("uid", uid).put("studentId", studentId).put("time", time).put("image", image)
        o.put("answers", JSONObject().apply { answers.forEach { (q, v) -> put(q.toString(), JSONArray(v)) } })
        o.put("status", JSONObject().apply { status.forEach { (q, v) -> put(q.toString(), v) } })
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): ScanRecord {
            val a = mutableMapOf<Int, List<Int>>()
            val s = mutableMapOf<Int, String>()
            o.optJSONObject("answers")?.let { k -> k.keys().forEach { q -> a[q.toInt()] = k.getJSONArray(q).toIntList() } }
            o.optJSONObject("status")?.let { k -> k.keys().forEach { q -> s[q.toInt()] = k.getString(q) } }
            return ScanRecord(o.getString("uid"), o.optString("studentId"), a, s, o.optLong("time"), o.optString("image"))
        }
    }
}

fun JSONArray.toIntList(): List<Int> = List(length()) { getInt(it) }
