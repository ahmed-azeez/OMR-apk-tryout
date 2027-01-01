@file:OptIn(ExperimentalMaterial3Api::class)

package com.omrgrader.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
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

    Scaffold(topBar = { Bar(L.t("students"), back = false, subtitle = "${Repo.students.size} ${L.t("studentsCount")}") }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = NAV_SPACE)) {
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
                } else EmptyState("🎓", L.t("noStudents"), L.t("importHint"))
            }
            items(list.take(2000), key = { it.id }) { s ->
                SoftCard(Modifier.padding(vertical = 4.dp), pad = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(SoftBrand), contentAlignment = Alignment.Center) {
                            Text(s.name.trim().firstOrNull()?.toString() ?: "؟", color = Brand, fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name.ifBlank { s.id }, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1)
                            val extra = listOf(s.dept, s.stage, s.group).filter { it.isNotBlank() }.joinToString(" · ")
                            if (extra.isNotEmpty()) Text(extra, fontSize = 12.sp, color = Muted, maxLines = 1)
                        }
                        Pill(s.id, Brand)
                    }
                }
            }
        }
    }
    if (askClear) ConfirmDialog(L.t("clearAll"), L.t("confirmDelete"), L.t("delete"), onDismiss = { askClear = false }) { Repo.clearStudents() }
}

@Composable
fun SettingsScreen() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version
    val ctx = LocalContext.current
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bmp = loadSquareImage(ctx, uri, 512)
        if (bmp != null) Repo.setLogo(bmp) else Toast.makeText(ctx, L.t("importFailed"), Toast.LENGTH_LONG).show()
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = try { Exports.restore(ctx, uri) } catch (t: Throwable) { false }
        Toast.makeText(ctx, L.t(if (ok) "restored" else "restoreFailed"), Toast.LENGTH_LONG).show()
    }
    Scaffold(topBar = { Bar(L.t("tabMore"), back = false) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = NAV_SPACE)) {
            SectionTitle(L.t("institute"))
            SoftCard(pad = 14.dp) {
                var inst by remember { mutableStateOf(Repo.institute) }
                OutlinedTextField(inst, { inst = it; Repo.setInstitute(it.trim()) }, label = { Text(L.t("instituteName")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(L.t("instituteHint"), fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val logo = Repo.logo()
                    Box(Modifier.size(64.dp).clip(CircleShape).background(SoftBrand), contentAlignment = Alignment.Center) {
                        if (logo != null) androidx.compose.foundation.Image(logo.asImageBitmap(), null,
                            contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp).clip(CircleShape))
                        else Text("🏛", fontSize = 28.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        SecondaryButton(if (logo == null) L.t("uploadLogo") else L.t("changeLogo"), Modifier.fillMaxWidth()) {
                            logoPicker.launch("image/*")
                        }
                        if (logo != null) TextButton(onClick = { Repo.setLogo(null) }) { Text(L.t("removeLogo"), color = Bad) }
                    }
                }
            }
            SectionTitle(L.t("language"))
            Row {
                AppChip("العربية", Repo.language == "ar") { Repo.setLanguage(ctx, "ar") }
                Spacer(Modifier.width(8.dp))
                AppChip("English", Repo.language == "en") { Repo.setLanguage(ctx, "en") }
            }
            SectionTitle(L.t("data"))
            MenuButton(L.t("backup"), Icons.Default.Share) {
                Exports.share(ctx, Exports.backup(ctx), "application/zip", "OMR Grader backup")
            }
            MenuButton(L.t("restore"), Icons.Default.Refresh) {
                restorePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
            MenuButton(L.t("template"), Icons.Default.Add) {
                Exports.share(ctx, Exports.studentTemplate(ctx), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
            }
            SectionTitle(L.t("aboutTitle"))
            SoftCard(pad = 14.dp) {
                Text("Bubble Exam 0.6.2", fontWeight = FontWeight.Bold, color = Ink)
                Text(L.t("about"), color = Muted, fontSize = 13.sp)
            }
        }
    }
}


/** Decode an image (downsampled), centre-crop it to a square and scale to [size] px. */
private fun loadSquareImage(ctx: android.content.Context, uri: android.net.Uri, size: Int): android.graphics.Bitmap? = try {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    var sample = 1
    while (minOf(opts.outWidth, opts.outHeight) / (sample * 2) >= size) sample *= 2
    val src = ctx.contentResolver.openInputStream(uri)?.use {
        android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }
    if (src == null) null else {
        val side = minOf(src.width, src.height)
        val sq = android.graphics.Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        android.graphics.Bitmap.createScaledBitmap(sq, size, size, true)
    }
} catch (t: Throwable) { null }
