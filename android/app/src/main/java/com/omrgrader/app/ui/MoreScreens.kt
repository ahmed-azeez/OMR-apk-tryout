@file:OptIn(ExperimentalMaterial3Api::class)

package com.omrgrader.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omrgrader.app.data.Repo
import com.omrgrader.app.io.Exports
import com.omrgrader.app.io.Xlsx

@Composable
fun StudentsScreen() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var askClear by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val rows = ctx.contentResolver.openInputStream(uri)!!.use { Xlsx.read(it, uri.toString()) }
            val list = Exports.parseStudents(rows)
            if (list.isEmpty()) throw IllegalStateException()
            Repo.replaceStudents(list, merge = true)
            Toast.makeText(ctx, "${L.t("imported")} ${list.size}", Toast.LENGTH_LONG).show()
        } catch (t: Throwable) {
            Toast.makeText(ctx, L.t("importFailed"), Toast.LENGTH_LONG).show()
        }
    }
    val list = Repo.students.values.filter {
        query.isBlank() || it.id.contains(query) || it.name.contains(query, true) || it.group.contains(query, true)
    }

    Scaffold(topBar = { Bar("${L.t("students")} (${Repo.students.size})") }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp)) {
            item {
                MenuButton(L.t("importStudents"), Icons.Default.Add, sub = L.t("importHint")) {
                    picker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel", "*/*"))
                }
                MenuButton(L.t("template"), Icons.Default.Share) {
                    Exports.share(ctx, Exports.studentTemplate(ctx), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                }
                if (Repo.students.isNotEmpty()) {
                    MenuButton(L.t("clearAll"), Icons.Default.Delete) { askClear = true }
                    OutlinedTextField(query, { query = it }, label = { Text(L.t("search")) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                } else Text(L.t("noStudents"), color = Color.Gray, modifier = Modifier.padding(20.dp))
            }
            items(list.take(2000), key = { it.id }) { s ->
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row {
                        Text(s.id, fontWeight = FontWeight.Bold, modifier = Modifier.width(90.dp))
                        Text(s.name)
                    }
                    val extra = listOf(s.dept, s.stage, s.group).filter { it.isNotBlank() }.joinToString(" · ")
                    if (extra.isNotEmpty()) Text(extra, fontSize = 12.sp, color = Color.Gray)
                }
                HorizontalDivider(color = Color(0xFFEEEEEE))
            }
        }
    }
    if (askClear) AlertDialog(
        onDismissRequest = { askClear = false },
        title = { Text(L.t("clearAll")) }, text = { Text(L.t("confirmDelete")) },
        confirmButton = { TextButton(onClick = { askClear = false; Repo.clearStudents() }) { Text(L.t("delete"), color = Bad) } },
        dismissButton = { TextButton(onClick = { askClear = false }) { Text(L.t("cancel")) } }
    )
}

@Composable
fun SettingsScreen() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val ctx = LocalContext.current
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = try { Exports.restore(ctx, uri) } catch (t: Throwable) { false }
        Toast.makeText(ctx, L.t(if (ok) "restored" else "restoreFailed"), Toast.LENGTH_LONG).show()
    }
    Scaffold(topBar = { Bar(L.t("settings")) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            Text(L.t("language"), fontWeight = FontWeight.Bold)
            Row(Modifier.padding(vertical = 6.dp)) {
                FilterChip(Repo.language == "ar", { Repo.setLanguage(ctx, "ar") }, label = { Text("العربية") })
                Spacer(Modifier.width(8.dp))
                FilterChip(Repo.language == "en", { Repo.setLanguage(ctx, "en") }, label = { Text("English") })
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            MenuButton(L.t("backup"), Icons.Default.Share) {
                Exports.share(ctx, Exports.backup(ctx), "application/zip", "OMR Grader backup")
            }
            MenuButton(L.t("restore"), Icons.Default.Refresh) {
                restorePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
            Spacer(Modifier.height(20.dp))
            Text(L.t("about"), color = Color.Gray, fontSize = 13.sp)
            Text("OMR Grader 0.1.0", color = Color.Gray, fontSize = 12.sp)
        }
    }
}
