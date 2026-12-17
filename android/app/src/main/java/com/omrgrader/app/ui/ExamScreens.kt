@file:OptIn(ExperimentalMaterial3Api::class)

package com.omrgrader.app.ui

import android.widget.Toast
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

// ------------------------------------------------------------------ Home
@Composable
fun HomeScreen() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    Scaffold(
        topBar = {
            Bar(L.t("appName"), back = false) {
                IconButton(onClick = { Nav.go(Scr.Students) }) { Icon(Icons.Default.Person, L.t("students")) }
                IconButton(onClick = { Nav.go(Scr.Settings) }) { Icon(Icons.Default.Settings, L.t("settings")) }
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { Nav.go(Scr.ExamEdit(null)) }, containerColor = Navy, contentColor = Color.White) {
                Icon(Icons.Default.Add, L.t("newExam"))
            }
        }
    ) { pad ->
        if (Repo.exams.isEmpty()) {
            Column(Modifier.padding(pad).fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(L.t("noExams"), color = Color.Gray)
            }
        } else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp)) {
            items(Repo.exams.toList(), key = { it.id }) { e ->
                val n = Repo.results(e.id).size
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { Nav.go(Scr.ExamHome(e.id)) },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF1F5F9))
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(e.title.ifBlank { e.id }, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("${e.totalQuestions} ${L.t("questions")} · $n ${L.t("scanned")} · " +
                                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(e.created)),
                            color = Color.DarkGray, fontSize = 13.sp)
                    }
                }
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
    val sections = remember { mutableStateListOf<Section>().apply { addAll(orig?.sections?.map { it.copy() } ?: listOf(Section())) } }

    fun save() {
        val total = sections.sumOf { it.count }
        if (total < 1 || total > 300) { Toast.makeText(ctx, L.t("tooMany"), Toast.LENGTH_SHORT).show(); return }
        val e = (orig ?: Exam(Repo.newExamId())).copy(
            title = title.trim(),
            idDigits = (idDigits.toIntOrNull() ?: 0).coerceIn(0, 10),
            arabicOptions = arabic,
            negative = negative.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
            sections = sections.map { it.copy(count = it.count.coerceIn(1, 300), options = it.options.coerceIn(2, 10)) }.toMutableList(),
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
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text(L.t("save")) }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun SectionCard(i: Int, s: Section, canDelete: Boolean, onChange: (Section) -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF1F5F9))) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${L.t("section")} ${i + 1}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (canDelete) IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, L.t("delete"), tint = Bad) }
            }
            OutlinedTextField(s.title, { onChange(s.copy(title = it)) }, label = { Text(L.t("sectionTitle")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(Modifier.padding(vertical = 4.dp)) {
                FilterChip(s.kind == "mcq", { onChange(s.copy(kind = "mcq")) }, label = { Text(L.t("mcq")) })
                Spacer(Modifier.width(8.dp))
                FilterChip(s.kind == "tf", { onChange(s.copy(kind = "tf")) }, label = { Text(L.t("tf")) })
            }
            Row {
                NumberField(L.t("nQuestions"), s.count, 1, 300, Modifier.weight(1f)) { onChange(s.copy(count = it)) }
                Spacer(Modifier.width(6.dp))
                if (s.kind == "mcq") {
                    NumberField(L.t("nOptions"), s.options, 2, 10, Modifier.weight(1f)) { onChange(s.copy(options = it)) }
                    Spacer(Modifier.width(6.dp))
                }
                var marks by remember(i) { mutableStateOf(fmtScore(s.marks)) }
                OutlinedTextField(marks, {
                    marks = it
                    it.replace(',', '.').toDoubleOrNull()?.let { m -> if (m > 0) onChange(s.copy(marks = m)) }
                }, label = { Text(L.t("marksEach")) }, modifier = Modifier.weight(1f), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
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

    Scaffold(topBar = { Bar(e.title.ifBlank { e.id }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8EEF5))) {
                Column(Modifier.padding(14.dp)) {
                    Text("${e.totalQuestions} ${L.t("questions")} · $pages ${L.t("pages")} · ${L.t("maxScore")}: ${fmtScore(e.maxScore())}")
                    Text("${L.t("answerKey")}: $keyDone / ${e.totalQuestions}",
                        color = if (keyDone == e.totalQuestions) Ok else Warn, fontWeight = FontWeight.Medium)
                    Text("${L.t("results")}: $nRes", color = Color.DarkGray)
                    Text("ID: ${e.id}", color = Color.Gray, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            MenuButton(L.t("editExam"), Icons.Default.Edit) { Nav.go(Scr.ExamEdit(id)) }
            MenuButton(L.t("answerKey"), Icons.Default.CheckCircle,
                sub = if (keyDone < e.totalQuestions) L.t("keyMissing") else "") { Nav.go(Scr.Key(id)) }
            MenuButton(L.t("printSheets"), Icons.Default.Share) { askCopies = true }
            MenuButton(L.t("scanSheets"), Icons.Default.PlayArrow,
                sub = if (keyDone < e.totalQuestions) L.t("keyMissing") else "") { Nav.go(Scr.Scan(id, false)) }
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
            if (busy) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
        }
    }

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
                        val f = withContext(Dispatchers.IO) {
                            SheetPdf.write(e, copies.toIntOrNull() ?: 1, File(ctx.cacheDir, "sheets_${e.id}.pdf"))
                        }
                        busy = false
                        Exports.open(ctx, f, "application/pdf")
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

    fun save() {
        e.key = key.filterValues { it.isNotEmpty() }.toMutableMap()
        e.qStatus = st.toMutableMap()
        Repo.saveExam(e)
        Toast.makeText(ctx, L.t("keySaved"), Toast.LENGTH_SHORT).show()
        Nav.back()
    }

    Scaffold(topBar = {
        Bar(L.t("answerKey")) {
            IconButton(onClick = { save() }) { Icon(Icons.Default.Check, L.t("save")) }
        }
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp)) {
            item {
                Text(L.t("keyHint"), color = Color.DarkGray, fontSize = 13.sp)
                MenuButton(L.t("scanKey"), Icons.Default.PlayArrow) { save(); Nav.go(Scr.Scan(id, true)) }
                Spacer(Modifier.height(6.dp))
            }
            items((1..e.totalQuestions).toList(), key = { it }) { q ->
                val status = st[q]
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("$q", Modifier.width(36.dp), fontWeight = FontWeight.Bold)
                    BubbleRow(e.optionLabels(q), key[q].orEmpty(), enabled = status == null,
                        ring = if (status == null) Navy else Color.LightGray) { o ->
                        val cur = key[q].orEmpty()
                        key[q] = if (o in cur) cur - o else (cur + o).sorted()
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        st[q] = when (status) { null -> "bonus"; "bonus" -> "cancel"; else -> "" }
                        if (st[q] == "") st.remove(q)
                    }) {
                        Text(when (status) { "bonus" -> L.t("bonus"); "cancel" -> L.t("cancelled"); else -> L.t("normal") },
                            fontSize = 12.sp, color = if (status == null) Color.Gray else Warn)
                    }
                }
                HorizontalDivider(color = Color(0xFFEEEEEE))
            }
            item { Spacer(Modifier.height(60.dp)) }
        }
    }
}
