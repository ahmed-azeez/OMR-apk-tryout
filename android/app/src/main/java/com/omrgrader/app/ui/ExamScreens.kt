@file:OptIn(ExperimentalMaterial3Api::class)

package com.omrgrader.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import com.omrgrader.app.grade.Grader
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omrgrader.app.data.Exam
import com.omrgrader.app.data.Repo
import com.omrgrader.app.data.Section
import com.omrgrader.app.io.Exports
import com.omrgrader.app.sheet.SheetLayout
import com.omrgrader.app.sheet.SheetPdf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------ Home (dashboard tab)
@Composable
fun HomeScreen() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val nSheets = Repo.exams.sumOf { Repo.results(it.id).size }
    val pcts = Repo.exams.flatMap { e -> Repo.results(e.id).map { Grader.grade(e, it).percent } }
    val avg = if (pcts.isEmpty()) "—" else "${Math.round(pcts.average())}%"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NAV_SPACE)) {
        GradientHeader(
            logo = Repo.logo(),
            title = Repo.institute.ifBlank { L.t("welcome") },
            subtitle = SimpleDateFormat("EEEE · yyyy-MM-dd", if (L.rtl) Locale("ar") else Locale.US).format(Date()),
            top = L.t("appTagline")
        ) {
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.14f))
                .clickable { Nav.tab = TAB_SCAN }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Accent, Color(0xFFFF9C7E)))),
                    contentAlignment = Alignment.Center) {
                    Text("⌖", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(L.t("startScan"), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                    Text(L.t("startScanSub"), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                }
                Text(if (L.rtl) "‹" else "›", color = Color.White, fontSize = 26.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("${Repo.exams.size}", L.t("exams"), Brand, "📝", Modifier.weight(1f).clickable { Nav.tab = TAB_EXAMS })
            StatTile("${Repo.students.size}", L.t("students"), Accent, "🎓", Modifier.weight(1f).clickable { Nav.tab = TAB_STUDENTS })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("$nSheets", L.t("sheetsGraded"), Accent, "✅", Modifier.weight(1f))
            StatTile(avg, L.t("avgScore"), Brand, "📊", Modifier.weight(1f))
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (Repo.exams.isEmpty()) {
                SectionTitle(L.t("threeSteps"))
                StepCard("1", L.t("step1"), L.t("step1Sub"), false) { Nav.go(Scr.ExamEdit(null)) }
                StepCard("2", L.t("step2"), L.t("step2Sub"), false) { Nav.go(Scr.ExamEdit(null)) }
                StepCard("3", L.t("step3"), L.t("step3Sub"), false) { Nav.tab = TAB_SCAN }
            } else {
                SectionTitle(L.t("recentExams"), action = L.t("all")) { Nav.tab = TAB_EXAMS }
                Repo.exams.take(4).forEach { ExamCard(it) }
            }
        }
    }
}

@Composable
private fun StepCard(n: String, title: String, text: String, done: Boolean, onClick: () -> Unit) {
    SoftCard(Modifier.padding(vertical = 5.dp), onClick = onClick, pad = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (done) Ok else Brand), contentAlignment = Alignment.Center) {
                Text(if (done) "✓" else n, color = Color.White, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, color = Ink)
                Text(text, fontSize = 12.sp, color = Muted)
            }
        }
    }
}

private fun keyDone(e: Exam) = (1..e.totalQuestions).count { e.qStatus[it] != null || e.key[it].orEmpty().isNotEmpty() }

@Composable
fun ExamCard(e: Exam, onClick: () -> Unit = { Nav.go(Scr.ExamHome(e.id)) }) {
    val n = Repo.results(e.id).size
    val kd = keyDone(e)
    SoftCard(Modifier.padding(vertical = 5.dp), onClick = onClick, pad = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(SoftBrand), contentAlignment = Alignment.Center) {
                Text("📝", fontSize = 20.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title.ifBlank { e.id }, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1)
                Text("${e.totalQuestions} ${L.t("questions")} · " + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(e.created)),
                    fontSize = 12.sp, color = Muted)
            }
            if (kd < e.totalQuestions) Pill(L.t("noKey"), Warn) else Pill("$n ${L.t("sheets")}", Ok)
        }
    }
}

// ------------------------------------------------------------------ Exams tab
@Composable
fun ExamsScreen() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    Scaffold(topBar = {
        Bar(L.t("exams"), back = false, subtitle = "${Repo.exams.size} ${L.t("exams")}")
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = NAV_SPACE)) {
            item { PrimaryButton("＋  " + L.t("newExam"), Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Nav.go(Scr.ExamEdit(null)) } }
            if (Repo.exams.isEmpty()) item { EmptyState("📝", L.t("noExams"), "") }
            items(Repo.exams.toList(), key = { it.id }) { ExamCard(it) }
        }
    }
}

// ------------------------------------------------------------------ Scan tab: pick an exam
@Composable
fun ScanTabScreen() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    Scaffold(topBar = { Bar(L.t("tabScan"), back = false, subtitle = L.t("pickExam")) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = NAV_SPACE)) {
            if (Repo.exams.isEmpty()) item {
                EmptyState("📷", L.t("noExamsScan"), "", action = L.t("newExam")) { Nav.go(Scr.ExamEdit(null)) }
            }
            items(Repo.exams.toList(), key = { it.id }) { e ->
                ExamCard(e) { if (keyDone(e) < e.totalQuestions) Nav.go(Scr.Key(e.id)) else Nav.go(Scr.Scan(e.id, false)) }
            }
        }
    }
}

// ------------------------------------------------------------------ Exam editor
@Composable
fun ExamEditScreen(id: String?) {
    val ctx = LocalContext.current
    val orig = remember(id) { id?.let { Repo.exam(it) } }
    var title by remember { mutableStateOf(orig?.title ?: "") }
    var idDigits by remember { mutableStateOf((orig?.idDigits ?: 4).toString()) }
    var arabic by remember { mutableStateOf(orig?.arabicOptions ?: false) }
    var negative by remember { mutableStateOf(fmtScore(orig?.negative ?: 0.0)) }
    var department by remember { mutableStateOf(orig?.department ?: "") }
    var stage by remember { mutableStateOf(orig?.stage ?: "") }
    val sections = remember { mutableStateListOf<Section>().apply { addAll(orig?.sections?.map { it.copy() } ?: listOf(Section())) } }

    fun save() {
        val total = sections.sumOf { it.count }
        if (total < 1 || total > 300) { Toast.makeText(ctx, L.t("tooMany"), Toast.LENGTH_SHORT).show(); return }
        val e = (orig ?: Exam(Repo.newExamId())).copy(
            title = title.trim(),
            idDigits = (idDigits.toIntOrNull() ?: 0).coerceIn(0, 10),
            arabicOptions = arabic,
            department = department.trim(),
            stage = stage.trim(),
            negative = negative.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
            sections = sections.map {
                val n = it.count.coerceIn(1, 300)
                it.copy(count = n, options = it.options.coerceIn(2, 20), attempt = if (it.attempt in 1 until n) it.attempt else 0)
            }.toMutableList(),
        )
        // drop key entries beyond the new question count / option range
        e.key = e.key.filter { (q, v) -> q <= e.totalQuestions && v.all { it < e.sectionOf(q).nOptions } }.toMutableMap()
        e.qStatus = e.qStatus.filter { it.key <= e.totalQuestions }.toMutableMap()
        Repo.saveExam(e)
        if (orig == null) Nav.replace(Scr.ExamHome(e.id)) else Nav.back()
    }

    Scaffold(topBar = {
        Bar(if (orig == null) L.t("newExam") else L.t("editExam")) {
            IconButton(onClick = { save() }) { Icon(Icons.Default.Check, L.t("save")) }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text(L.t("examTitle")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Row {
                OutlinedTextField(department, { department = it }, label = { Text(L.t("dept")) }, modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(stage, { stage = it }, label = { Text(L.t("stage")) }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Text(L.t("printedOnSheet"), fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(idDigits, { idDigits = it.filter(Char::isDigit).take(2) }, label = { Text(L.t("idDigits")) },
                    modifier = Modifier.weight(1f), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(negative, { negative = it }, label = { Text(L.t("negative")) },
                    modifier = Modifier.weight(1f), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                Text(L.t("arabicOptions"), Modifier.weight(1f))
                Switch(arabic, { arabic = it })
            }
            HorizontalDivider()
            Text("${L.t("sections")} (${sections.sumOf { it.count }} ${L.t("questions")})",
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
            sections.forEachIndexed { i, s ->
                SectionCard(i, s, canDelete = sections.size > 1, onChange = { sections[i] = it }, onDelete = { sections.removeAt(i) })
            }
            TextButton(onClick = { sections.add(Section(count = 10, kind = sections.last().kind, options = sections.last().options, marks = sections.last().marks)) }) {
                Icon(Icons.Default.Add, null); Text(L.t("addSection"))
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton(L.t("save"), Modifier.fillMaxWidth()) { save() }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun SectionCard(i: Int, s: Section, canDelete: Boolean, onChange: (Section) -> Unit, onDelete: () -> Unit) {
    SoftCard(Modifier.padding(vertical = 6.dp), pad = 12.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${L.t("section")} ${i + 1}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (canDelete) IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, L.t("delete"), tint = Bad) }
            }
            OutlinedTextField(s.title, { onChange(s.copy(title = it)) }, label = { Text(L.t("sectionTitle")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(Modifier.padding(vertical = 4.dp)) {
                AppChip(L.t("mcq"), s.kind == "mcq") { onChange(s.copy(kind = "mcq")) }
                Spacer(Modifier.width(8.dp))
                AppChip(L.t("tf"), s.kind == "tf") { onChange(s.copy(kind = "tf")) }
            }
            Row {
                NumberField(L.t("nQuestions"), s.count, 1, 300, Modifier.weight(1f)) { onChange(s.copy(count = it)) }
                Spacer(Modifier.width(6.dp))
                if (s.kind == "mcq") {
                    NumberField(L.t("nOptions"), s.options, 2, 20, Modifier.weight(1f)) { onChange(s.copy(options = it)) }
                    Spacer(Modifier.width(6.dp))
                }
                var marks by remember(i) { mutableStateOf(fmtScore(s.marks)) }
                OutlinedTextField(marks, {
                    marks = it
                    it.replace(',', '.').toDoubleOrNull()?.let { m -> if (m > 0) onChange(s.copy(marks = m)) }
                }, label = { Text(L.t("marksEach")) }, modifier = Modifier.weight(1f), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            // "answer any N of M"
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                NumberField(L.t("answerAny"), s.attempt, 0, s.count, Modifier.weight(1f)) { onChange(s.copy(attempt = it)) }
                Spacer(Modifier.width(8.dp))
                Text(if (s.isOptional) "${s.attempt} ${L.t("of")} ${s.count}" else L.t("allRequired"),
                    color = if (s.isOptional) Accent else Muted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            if (s.isOptional) {
                Text(L.t("ifMore"), fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 4.dp)) {
                    AppChip(L.t("pickFirst"), s.pick != "best") { onChange(s.copy(pick = "first")) }
                    Spacer(Modifier.width(8.dp))
                    AppChip(L.t("pickBest"), s.pick == "best") { onChange(s.copy(pick = "best")) }
                }
                Text("${L.t("maxScore")}: ${fmtScore(s.attempt * s.marks)}", fontSize = 12.sp, color = Muted,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
fun NumberField(label: String, value: Int, min: Int, max: Int, modifier: Modifier, onValue: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(text, {
        text = it.filter(Char::isDigit).take(3)
        text.toIntOrNull()?.let { v -> if (v in min..max) onValue(v) }
    }, label = { Text(label) }, modifier = modifier, singleLine = true,
        isError = (text.toIntOrNull() ?: -1) !in min..max,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

// ------------------------------------------------------------------ Exam home
@Composable
fun ExamHomeScreen(id: String) {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val e = Repo.exam(id) ?: run { Nav.back(); return }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var askCopies by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val pages = remember(e) { SheetLayout.layout(e).size }
    val nRes = Repo.results(id).size
    val keyDone = (1..e.totalQuestions).count { e.qStatus[it] != null || e.key[it].orEmpty().isNotEmpty() }

    Scaffold(topBar = { Bar(e.title.ifBlank { e.id }, subtitle = "ID: ${e.id}") }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("${e.totalQuestions}", L.t("questions"), Brand, "📝", Modifier.weight(1f))
                StatTile("$nRes", L.t("sheetsGraded"), Accent, "✅", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("$pages ${L.t("pages")}", Brand); Spacer(Modifier.width(6.dp))
                Pill("${L.t("maxScore")}: ${fmtScore(e.maxScore())}", Info); Spacer(Modifier.width(6.dp))
                Pill("${L.t("answerKey")} $keyDone/${e.totalQuestions}", if (keyDone == e.totalQuestions) Ok else Warn)
            }
            Spacer(Modifier.height(10.dp))
            MenuButton(L.t("editExam"), Icons.Default.Edit) { Nav.go(Scr.ExamEdit(id)) }
            MenuButton(L.t("answerKey"), Icons.Default.CheckCircle,
                sub = if (keyDone < e.totalQuestions) "⚠ " + L.t("keyMissing") else "") { Nav.go(Scr.Key(id)) }
            MenuButton(L.t("printSheets"), Icons.Default.Share) { askCopies = true }
            MenuButton(L.t("scanSheets"), Icons.Default.PlayArrow,
                sub = if (keyDone < e.totalQuestions) "⚠ " + L.t("keyMissing") else "") { Nav.go(Scr.Scan(id, false)) }
            MenuButton("${L.t("results")} ($nRes)", Icons.Default.List) { Nav.go(Scr.Results(id)) }
            MenuButton(L.t("itemAnalysis"), Icons.Default.Star, enabled = nRes > 0) { Nav.go(Scr.Analysis(id)) }
            MenuButton(L.t("exportExcel"), Icons.Default.Info, enabled = nRes > 0) {
                busy = true
                scope.launch {
                    val f = withContext(Dispatchers.IO) { Exports.examWorkbook(ctx, e) }
                    busy = false
                    Exports.share(ctx, f, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", e.title)
                }
            }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { askDelete = true }) {
                Icon(Icons.Default.Delete, null, tint = Bad); Text(L.t("deleteExam"), color = Bad)
            }
        }
    }
    BusyOverlay(busy)

    if (askCopies) {
        var copies by remember { mutableStateOf("1") }
        AlertDialog(
            onDismissRequest = { askCopies = false },
            title = { Text(L.t("printSheets")) },
            text = {
                OutlinedTextField(copies, { copies = it.filter(Char::isDigit).take(3) }, label = { Text(L.t("copies")) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = {
                TextButton(onClick = {
                    askCopies = false; busy = true
                    scope.launch {
                        val n = (copies.toIntOrNull() ?: 1).coerceIn(1, 500)
                        val f = withContext(Dispatchers.IO) {
                            SheetPdf.write(e, n, File(ctx.cacheDir, "sheets_${e.id}.pdf"))
                        }
                        busy = false
                        Nav.go(Scr.SheetPreview(e.id, f.path, n))
                    }
                }) { Text(L.t("ok")) }
            },
            dismissButton = { TextButton(onClick = { askCopies = false }) { Text(L.t("cancel")) } }
        )
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(L.t("deleteExam")) },
            text = { Text(L.t("confirmDelete")) },
            confirmButton = { TextButton(onClick = { askDelete = false; Repo.deleteExam(id); Nav.back() }) { Text(L.t("delete"), color = Bad) } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(L.t("cancel")) } }
        )
    }
}

// ------------------------------------------------------------------ Answer key
@Composable
fun KeyScreen(id: String) {
    val e = Repo.exam(id) ?: run { Nav.back(); return }
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val key = remember(Repo.version) { mutableStateMapOf<Int, List<Int>>().apply { putAll(e.key) } }
    val st = remember(Repo.version) { mutableStateMapOf<Int, String>().apply { putAll(e.qStatus) } }

    var askIncomplete by remember { mutableStateOf(false) }
    val done = (1..e.totalQuestions).count { st[it] != null || key[it].orEmpty().isNotEmpty() }
    val missing = e.totalQuestions - done

    fun save() {
        e.key = key.filterValues { it.isNotEmpty() }.toMutableMap()
        e.qStatus = st.toMutableMap()
        Repo.saveExam(e)
        Toast.makeText(ctx, L.t("keySaved"), Toast.LENGTH_SHORT).show()
        Nav.back()
    }
    fun confirmSave() { if (missing > 0) askIncomplete = true else save() }

    Scaffold(
        topBar = {
            Bar(L.t("answerKey"), subtitle = "$done / ${e.totalQuestions} ${L.t("keyProgress")}") {
                IconButton(onClick = { confirmSave() }) { Icon(Icons.Default.Check, L.t("save"), tint = Color.White) }
            }
        },
        bottomBar = {
            // clear, always-visible confirm button with progress
            Column(Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$done / ${e.totalQuestions}", fontWeight = FontWeight.Bold, color = if (missing == 0) Ok else Warn)
                    Spacer(Modifier.width(8.dp))
                    LinearProgressIndicator(
                        progress = { if (e.totalQuestions == 0) 0f else done.toFloat() / e.totalQuestions },
                        modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (missing == 0) Ok else Accent, trackColor = Line
                    )
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton("✓  " + L.t("saveKey"), Modifier.fillMaxWidth(), color = if (missing == 0) Ok else Accent) { confirmSave() }
            }
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp)) {
            item {
                Text(L.t("keyHint"), color = Muted, fontSize = 13.sp)
                MenuButton(L.t("scanKey"), Icons.Default.PlayArrow) {
                    e.key = key.filterValues { it.isNotEmpty() }.toMutableMap(); e.qStatus = st.toMutableMap()
                    Repo.saveExam(e); Nav.replace(Scr.Scan(id, true))
                }
                Spacer(Modifier.height(6.dp))
            }
            items((1..e.totalQuestions).toList(), key = { it }) { q ->
                val status = st[q]
                QuestionLine(q, e.sectionOf(q).nOptions, trailing = {
                    TextButton(onClick = {
                        st[q] = when (status) { null -> "bonus"; "bonus" -> "cancel"; else -> "" }
                        if (st[q] == "") st.remove(q)
                    }) {
                        Text(when (status) { "bonus" -> L.t("bonus"); "cancel" -> L.t("cancelled"); else -> L.t("normal") },
                            fontSize = 12.sp, color = if (status == null) Color.Gray else Warn)
                    }
                }) { m ->
                    BubbleRow(e.optionLabels(q), key[q].orEmpty(), m, enabled = status == null,
                        ring = if (status == null) Navy else Color.LightGray) { o ->
                        val cur = key[q].orEmpty()
                        key[q] = if (o in cur) cur - o else (cur + o).sorted()
                    }
                }
                HorizontalDivider(color = Color(0xFFEEEEEE))
            }
            item { Spacer(Modifier.height(60.dp)) }
        }
    }
    if (askIncomplete) ConfirmDialog(L.t("keyIncompleteTitle"), "$missing ${L.t("keyIncomplete")}", L.t("saveAnyway"),
        danger = false, onDismiss = { askIncomplete = false }) { save() }
}
