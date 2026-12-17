@file:OptIn(ExperimentalMaterial3Api::class)

package com.omrgrader.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omrgrader.app.data.Exam
import com.omrgrader.app.data.Repo
import com.omrgrader.app.grade.AnalysisResult
import com.omrgrader.app.grade.Grader
import com.omrgrader.app.grade.ItemAnalysis
import com.omrgrader.app.grade.ItemStat
import com.omrgrader.app.io.Exports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

@Composable
private fun ExportAction(e: Exam) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    IconButton(onClick = {
        scope.launch {
            val f = withContext(Dispatchers.IO) { Exports.examWorkbook(ctx, e) }
            Exports.share(ctx, f, XLSX, e.title)
        }
    }) { Icon(Icons.Default.Share, L.t("exportExcel")) }
}

// ------------------------------------------------------------------ Results list
@Composable
fun ResultsScreen(id: String) {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val e = Repo.exam(id) ?: run { Nav.back(); return }
    var query by remember { mutableStateOf("") }
    var byScore by remember { mutableStateOf(false) }
    val rows = Repo.results(id).map { r -> Triple(r, Grader.grade(e, r), Repo.student(r.studentId)) }
        .filter { (r, _, s) -> query.isBlank() || r.studentId.contains(query) || (s?.name?.contains(query, true) ?: false) }
        .let { l -> if (byScore) l.sortedByDescending { it.second.score } else l.sortedBy { it.first.studentId } }

    Scaffold(topBar = { Bar("${L.t("results")} – ${e.title}") { if (Repo.results(id).isNotEmpty()) ExportAction(e) } }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp)) {
            item {
                OutlinedTextField(query, { query = it }, label = { Text(L.t("search")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.padding(vertical = 6.dp)) {
                    AppChip(L.t("studentId"), !byScore) { byScore = false }
                    Spacer(Modifier.width(8.dp))
                    AppChip(L.t("score"), byScore) { byScore = true }
                }
                if (rows.isEmpty()) Text(L.t("noResults"), color = Color.Gray, modifier = Modifier.padding(20.dp))
                else {
                    val m = rows.map { it.second.score }.average()
                    Text("n = ${rows.size} · ${L.t("mean")} = ${fmt(m, 2)} / ${fmtScore(e.maxScore())}", color = Muted)
                }
            }
            items(rows, key = { it.first.uid }) { (r, g, s) ->
                SoftCard(Modifier.padding(vertical = 5.dp), onClick = { Nav.go(Scr.Review(id, r.uid)) }, pad = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.studentId.ifBlank { "?" }, fontWeight = FontWeight.Bold)
                        Text(s?.name ?: L.t("unknownStudent"), color = if (s == null) Warn else Muted, fontSize = 13.sp)
                        if (r.needsReview > 0) Text("⚠ ${L.t("needsReview")}: ${r.needsReview}", color = Warn, fontSize = 12.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${fmtScore(g.score)} / ${fmtScore(g.max)}", fontWeight = FontWeight.Bold, color = Navy)
                        Pill("${fmt(g.percent, 1)}%", if (g.percent >= 50) Ok else Bad)
                    }
                }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Item analysis
@Composable
fun AnalysisScreen(id: String) {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val e = Repo.exam(id) ?: run { Nav.back(); return }
    val a: AnalysisResult? = remember(Repo.version) { ItemAnalysis.run(e, Repo.results(id)) }
    var open by remember { mutableStateOf<Int?>(null) }
    var onlyFlagged by remember { mutableStateOf(false) }

    Scaffold(topBar = { Bar(L.t("itemAnalysis")) { ExportAction(e) } }) { pad ->
        if (a == null) {
            Column(Modifier.padding(pad).fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text(L.t("noResults"))
            }
            return@Scaffold
        }
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp)) {
            item {
                if (a.n < 5 || a.k < e.totalQuestions) Text(L.t("needMore"), color = Warn, fontSize = 13.sp)
                SoftCard(Modifier.padding(vertical = 6.dp), pad = 14.dp) {
                    Column {
                        StatRow(L.t("students"), a.n.toString(), L.t("itemsAnalysed"), a.k.toString())
                        StatRow(L.t("mean"), "${fmt(a.mean)} / ${fmtScore(a.maxScore)}", "SD", fmt(a.sd))
                        StatRow(L.t("median"), fmt(a.median), "Min–Max", "${fmtScore(a.min)}–${fmtScore(a.max)}")
                        StatRow("KR-20", fmt(a.kr20), "SEM (raw)", fmt(a.sem))
                    }
                }
                Histogram(a.scores, a.maxScore)
                Text("p = ${L.t("difficulty")} · D = ${L.t("discrimination")} · r = corrected point-biserial",
                    fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(vertical = 6.dp))
                Row {
                    AppChip(L.t("all"), !onlyFlagged) { onlyFlagged = false }
                    Spacer(Modifier.width(8.dp))
                    AppChip(L.t("flags"), onlyFlagged) { onlyFlagged = true }
                }
            }
            items(a.items.filter { !onlyFlagged || it.flags.isNotEmpty() }, key = { it.q }) { it2 ->
                ItemCard(e, it2, open == it2.q) { open = if (open == it2.q) null else it2.q }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

@Composable
private fun StatRow(k1: String, v1: String, k2: String, v2: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text("$k1: ", color = Muted); Text(v1, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text("$k2: ", color = Muted); Text(v2, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Histogram(scores: List<Double>, max: Double) {
    val bins = 10
    val counts = IntArray(bins)
    for (s in scores) counts[((s / maxOf(max, 1e-9)) * bins).toInt().coerceIn(0, bins - 1)]++
    val top = (counts.maxOrNull() ?: 1).coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(110.dp).padding(vertical = 6.dp)) {
        val w = size.width / bins
        for (i in 0 until bins) {
            val h = size.height * counts[i] / top
            drawRect(if (i < bins / 2) Accent else Brand,
                topLeft = Offset(i * w + 3f, size.height - h), size = Size(w - 6f, h))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text("0", fontSize = 11.sp, color = Color.Gray, modifier = Modifier.weight(1f))
        Text("50%", fontSize = 11.sp, color = Color.Gray, modifier = Modifier.weight(1f))
        Text(fmtScore(max), fontSize = 11.sp, color = Color.Gray)
    }
}

@Composable
private fun ItemCard(e: Exam, s: ItemStat, expanded: Boolean, onClick: () -> Unit) {
    val bad = s.flags.any { it == "negative" || it == "poor" }
    SoftCard(Modifier.padding(vertical = 5.dp), onClick = onClick, pad = 12.dp,
        color = if (s.flags.isEmpty()) Color.White else if (bad) Color(0xFFFDECEB) else Color(0xFFFFF6E5)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Q${s.q}", fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
                Text("p ${fmt(s.p)}", Modifier.weight(1f))
                Text("D ${fmt(s.d)}", Modifier.weight(1f))
                Text("r ${fmt(s.rpb)}", Modifier.weight(1f))
            }
            s.flags.forEach { Text("• " + L.t("flag_$it"), fontSize = 12.sp, color = if (it == "negative") Bad else Warn) }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                val labels = e.optionLabels(s.q)
                val key = e.key[s.q].orEmpty()
                Row { Text(L.t("option"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Text(L.t("all"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Text(L.t("upper"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Text(L.t("lower"), Modifier.weight(1f), fontWeight = FontWeight.Bold) }
                labels.forEachIndexed { o, lab ->
                    val col = if (o in key) Ok else Color.Black
                    Row {
                        Text(lab + if (o in key) " ✓" else "", Modifier.weight(1f), color = col)
                        Text(fmt(s.optionAll[o] * 100, 0) + "%", Modifier.weight(1f), color = col)
                        Text(fmt(s.optionUpper[o] * 100, 0) + "%", Modifier.weight(1f), color = col)
                        Text(fmt(s.optionLower[o] * 100, 0) + "%", Modifier.weight(1f), color = col)
                    }
                }
                Text("${L.t("blank")} ${fmt(s.blank * 100, 0)}% · ${L.t("multiple")} ${fmt(s.multi * 100, 0)}% · ${L.t("alphaIfDeleted")} ${fmt(s.alphaIfDeleted)}",
                    fontSize = 12.sp, color = Muted)
            }
        }
    }
}
