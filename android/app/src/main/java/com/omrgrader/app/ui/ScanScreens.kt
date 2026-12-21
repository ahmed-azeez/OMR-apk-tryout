@file:OptIn(ExperimentalMaterial3Api::class)

package com.omrgrader.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.omrgrader.app.data.Exam
import com.omrgrader.app.data.Repo
import com.omrgrader.app.data.ScanRecord
import com.omrgrader.app.grade.Grader
import com.omrgrader.app.io.Exports
import com.omrgrader.app.scan.ScanResult
import com.omrgrader.app.scan.Scanner
import com.omrgrader.app.sheet.SheetLayout
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

// ------------------------------------------------------------------ Camera scanning
@Composable
fun ScanScreen(id: String, keyMode: Boolean) {
    val e = Repo.exam(id) ?: run { Nav.back(); return }
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    Scaffold(topBar = { Bar(if (keyMode) L.t("scanKey") else L.t("scanSheets")) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (!granted) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(L.t("camPermission"))
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(L.t("grant")) { launcher.launch(Manifest.permission.CAMERA) }
                }
            } else CameraScanner(e, keyMode)
        }
    }
}

@Composable
private fun CameraScanner(e: Exam, keyMode: Boolean) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val pages = remember(e) { SheetLayout.layout(e) }
    var message by remember { mutableStateOf(L.t("aim")) }
    var msgColor by remember { mutableStateOf(Color.White) }
    var pageIdx by remember { mutableStateOf(0) }
    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    val main = remember { Handler(Looper.getMainLooper()) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val busy = remember { AtomicBoolean(false) }
    val done = remember { AtomicBoolean(false) }
    // accumulated answers across pages of one student
    val acc = remember { ScanAcc() }

    fun onFrame(img: ImageProxy) {
        if (done.get() || !busy.compareAndSet(false, true)) { img.close(); return }
        try {
            val w = img.width; val h = img.height
            val data = ByteArray(w * h)
            val rot = img.imageInfo.rotationDegrees
            try {
                val plane = img.planes[0]
                val buf = plane.buffer
                val rs = plane.rowStride
                if (rs == w) buf.get(data, 0, w * h)
                else for (r in 0 until h) { buf.position(r * rs); buf.get(data, r * w, w) }
            } finally {
                img.close()
            }
            val gray = Scanner.yPlaneToMat(data, w, h, rot)
            var expected = acc.page
            if (pages.size > 1) {
                val qr = SheetLayout.parseQr(Scanner.readQr(gray))
                if (qr != null) {
                    if (qr.first != e.id) {
                        gray.release()
                        main.post { message = L.t("wrongExam"); msgColor = Color(0xFFFFAB91) }
                        return
                    }
                    expected = qr.second.coerceIn(0, pages.size - 1)
                }
            }
            val res: ScanResult = Scanner.scan(gray, pages[expected], wantOverlay = false)
            gray.release()
            if (!res.ok) {
                if (++acc.misses > 6) acc.reset()      // sheet moved away: start the average again
                main.post {
                    if (res.markersFound > 0) {
                        message = "${L.t("retake")} (${res.markersFound}/${res.markersExpected} ${L.t("markersSeen")})"
                        msgColor = Color(0xFFFFE082)
                    } else { message = L.t("aim"); msgColor = Color.White }
                }
                return
            }
            // average the measurements of FRAMES good frames of the same page: reduces
            // camera noise / blur; restart if the sheet in view changed (big ink difference)
            acc.misses = 0
            if (acc.framePage != expected) acc.reset()
            acc.framePage = expected
            val prevAvg = if (acc.frames.isEmpty()) null else Scanner.average(acc.frames)
            if (prevAvg != null && prevAvg.indices.any { kotlin.math.abs(prevAvg[it][0] - res.features[it][0]) > 0.35 }) acc.reset()
            acc.frames.add(res.features)
            acc.lastBase?.release()
            acc.lastBase = res.base; acc.lastCentres = res.centres; acc.lastMarkers = res.markerPts
            acc.framePage = expected
            if (acc.frames.size < FRAMES) {
                val k = acc.frames.size
                main.post { message = "${L.t("holdStill")}  ${"●".repeat(k)}${"○".repeat(FRAMES - k)}"; msgColor = Color(0xFFA5D6A7) }
                return
            }
            val avg = Scanner.average(acc.frames)
            val d = Scanner.decide(pages[expected], avg)
            val overlay = acc.lastBase?.let { Scanner.renderOverlay(it, acc.lastCentres, acc.lastMarkers, d.states) }
            acc.reset()
            acc.answers.putAll(d.answers)
            acc.status.putAll(d.status)
            if (expected == 0 || acc.studentId.isEmpty()) { acc.studentId = d.studentId; acc.idOk = d.idOk; acc.overlay = overlay }
            acc.pagesDone.add(expected)
            val remaining = pages.indices.firstOrNull { it !in acc.pagesDone }
            if (remaining != null) {
                acc.page = remaining
                main.post { pageIdx = remaining; message = "${L.t("nextPage")} ${remaining + 1}"; msgColor = Color(0xFF90CAF9) }
                Thread.sleep(1200)
                return
            }
            done.set(true)
            main.post { finish(e, keyMode, acc, ctx) }
        } catch (t: Throwable) {
            main.post { message = "Error: ${t.message}" }
        } finally {
            busy.set(false)
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            val pv = PreviewView(c)
            val future = ProcessCameraProvider.getInstance(c)
            future.addListener({
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                val selector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy(Size(1920, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(selector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { onFrame(it) }
                try {
                    provider.unbindAll()
                    camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (t: Throwable) {
                    Toast.makeText(c, "Camera error: ${t.message}", Toast.LENGTH_LONG).show()
                }
            }, ContextCompat.getMainExecutor(c))
            pv
        })
        // guide overlay
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000)).padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, color = msgColor, fontWeight = FontWeight.Bold)
            if (pages.size > 1) Text("${L.t("page")} ${pageIdx + 1} ${L.t("of")} ${pages.size}", color = Color.White, fontSize = 13.sp)
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(20.dp)) {
            OutlinedButton(onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) },
                colors = ButtonDefaults.outlinedButtonColors(containerColor = if (torch) Accent else Color(0x99000000), contentColor = Color.White)) {
                Icon(Icons.Default.Star, null); Text(" " + L.t("torch"))
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            done.set(true)
            try { ProcessCameraProvider.getInstance(ctx).get().unbindAll() } catch (_: Throwable) {}
            executor.shutdown()
        }
    }
}

private const val FRAMES = 3

private class ScanAcc {
    var page = 0
    var misses = 0
    var framePage = -1
    val frames = mutableListOf<Array<DoubleArray>>()
    var lastBase: org.opencv.core.Mat? = null
    var lastCentres: Array<DoubleArray> = emptyArray()
    var lastMarkers: Array<DoubleArray> = emptyArray()
    fun reset() {
        frames.clear(); misses = 0
        lastBase?.release(); lastBase = null
    }
    val answers = sortedMapOf<Int, List<Int>>()
    val status = sortedMapOf<Int, String>()
    var studentId = ""
    var idOk = true
    var overlay: Bitmap? = null
    val pagesDone = mutableSetOf<Int>()
}

private fun finish(e: Exam, keyMode: Boolean, acc: ScanAcc, ctx: android.content.Context) {
    if (keyMode) {
        for ((q, a) in acc.answers) if (a.isNotEmpty()) e.key[q] = a
        Repo.saveExam(e)
        Toast.makeText(ctx, L.t("keySaved"), Toast.LENGTH_SHORT).show()
        Nav.back()
        return
    }
    val st = acc.status.toMutableMap()
    Pending.record = ScanRecord(UUID.randomUUID().toString(), acc.studentId, acc.answers.toMutableMap(), st)
    Pending.overlay = acc.overlay
    Nav.replace(Scr.Review(e.id, null))
}

// ------------------------------------------------------------------ Review / edit a result
@Composable
fun ReviewScreen(examId: String, uid: String?) {
    val e = Repo.exam(examId) ?: run { Nav.back(); return }
    val ctx = LocalContext.current
    val original = remember(uid) { if (uid == null) Pending.record else Repo.results(examId).firstOrNull { it.uid == uid } }
        ?: run { Nav.back(); return }
    val overlay: Bitmap? = remember(uid) {
        if (uid == null) Pending.overlay
        else original.image.takeIf { it.isNotEmpty() }?.let { android.graphics.BitmapFactory.decodeFile(Repo.imageFile(it).path) }
    }
    var sid by remember { mutableStateOf(original.studentId) }
    val answers = remember { mutableStateMapOf<Int, List<Int>>().apply { putAll(original.answers) } }
    val status = remember { mutableStateMapOf<Int, String>().apply { putAll(original.status) } }
    var onlyProblems by remember { mutableStateOf(original.status.values.any { it != "ok" }) }
    var bigImage by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }

    val rec = ScanRecord(original.uid, sid.trim(), answers.toMutableMap(), status.toMutableMap(), original.time, original.image)
    val g = Grader.grade(e, rec)
    val student = Repo.student(sid.trim())
    val dup = Repo.results(examId).any { it.studentId == sid.trim() && it.uid != original.uid && sid.isNotBlank() }

    fun save(next: Boolean) {
        if (dup) Repo.results(examId).filter { it.studentId == sid.trim() && it.uid != original.uid }
            .forEach { Repo.deleteRecord(examId, it.uid) }
        if (uid == null && overlay != null) {
            val name = rec.uid + ".jpg"
            try {
                FileOutputStream(Repo.imageFile(name)).use { overlay.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                rec.image = name
            } catch (_: Throwable) {}
        }
        Repo.saveRecord(examId, rec)
        Pending.record = null; Pending.overlay = null
        if (next) Nav.replace(Scr.Scan(examId, false)) else Nav.back()
    }

    fun resultText(): String = buildString {
        append(e.title).append('\n')
        append(L.t("studentId")).append(": ").append(rec.studentId)
        student?.name?.takeIf { it.isNotBlank() }?.let { append(" – ").append(it) }
        append('\n').append(L.t("score")).append(": ").append(fmtScore(g.score)).append(" / ").append(fmtScore(g.max))
        append(" (").append(fmt(g.percent, 1)).append("%)\n")
        append(L.t("correct")).append(' ').append(g.correct).append(" · ")
        append(L.t("wrong")).append(' ').append(g.wrong).append(" · ")
        append(L.t("blank")).append(' ').append(g.blank)
    }

    // after a fresh scan, Back = save and return to the camera for the next sheet (EvalBee style)
    val backToScanner = {
        save(true)
        Toast.makeText(ctx, L.t("savedNext"), Toast.LENGTH_SHORT).show()
    }
    if (uid == null) BackHandler { backToScanner() }

    Scaffold(topBar = {
        Bar(L.t("review"), onBack = if (uid == null) backToScanner else null) {
            if (uid != null) {
                IconButton(onClick = { Exports.shareText(ctx, resultText()) }) { Icon(Icons.Default.Share, L.t("shareResult")) }
                IconButton(onClick = { askDelete = true }) { Icon(Icons.Default.Delete, L.t("delete")) }
            }
            IconButton(onClick = { save(false) }) { Icon(Icons.Default.Check, L.t("save")) }
        }
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp)) {
            item {
                SoftCard(pad = 14.dp) {
                    Column {
                        Text("${fmtScore(g.score)} / ${fmtScore(g.max)}   (${fmt(g.percent, 1)}%)",
                            fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Navy)
                        Text("${L.t("correct")} ${g.correct} · ${L.t("wrong")} ${g.wrong} · ${L.t("blank")} ${g.blank}")
                        val nRev = status.values.count { it == "review" }
                        if (nRev > 0) Text("${L.t("needsReview")}: $nRev", color = Warn, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(sid, { sid = it.filter { c -> c.isLetterOrDigit() }.take(12) },
                    label = { Text(L.t("studentId")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = sid.contains('?') || sid.isBlank(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(student?.let { listOf(it.name, it.dept, it.stage, it.group).filter { s -> s.isNotBlank() }.joinToString(" · ") }
                    ?: L.t("unknownStudent"), color = if (student == null) Warn else Ok, modifier = Modifier.padding(4.dp))
                if (dup) Text(L.t("duplicate"), color = Bad, fontSize = 13.sp)
                if (overlay != null) {
                    Image(overlay.asImageBitmap(), null,
                        Modifier.fillMaxWidth().heightIn(max = if (bigImage) 900.dp else 260.dp).clickable { bigImage = !bigImage },
                        contentScale = ContentScale.Fit)
                }
                if (e.hasOptional) Text(L.t("optionalHint"), fontSize = 12.sp, color = Accent, modifier = Modifier.padding(top = 4.dp))
                Text(L.t("reviewHint"), fontSize = 12.sp, color = Muted, modifier = Modifier.padding(vertical = 6.dp))
                Row {
                    AppChip(L.t("needsReview"), onlyProblems) { onlyProblems = true }
                    Spacer(Modifier.width(8.dp))
                    AppChip(L.t("all"), !onlyProblems) { onlyProblems = false }
                }
            }
            val qs = (1..e.totalQuestions).filter { !onlyProblems || (status[it] ?: "ok") != "ok" || g.perQ[it] == 0 }
            items(qs, key = { it }) { q ->
                val stq = status[q] ?: "ok"
                val res = g.perQ[q]
                val ring = when {
                    res == Grader.NOT_COUNTED -> Color(0xFFB0B5C0)
                    stq == "review" -> Warn
                    e.qStatus[q] == "cancel" -> Color.LightGray
                    res == 1 -> Ok
                    res == 0 -> Bad
                    else -> Color.Gray
                }
                val keyTxt = e.key[q].orEmpty().joinToString("/") { e.optionLabels(q).getOrElse(it) { "?" } }
                QuestionLine(q, e.sectionOf(q).nOptions, numColor = ring, trailing = {
                    Text(if (res == Grader.NOT_COUNTED) L.t("notCounted") else if (stq == "review") "⚠" else keyTxt,
                        color = if (stq == "review") Warn else Color.Gray, fontSize = 12.sp)
                }) { m ->
                    BubbleRow(e.optionLabels(q), answers[q].orEmpty(), m, ring = ring) { o ->
                        val cur = answers[q].orEmpty()
                        val nw = if (o in cur) cur - o else (cur + o).sorted()
                        answers[q] = nw
                        status[q] = when (nw.size) { 0 -> "blank"; 1 -> "ok"; else -> "multi" }
                    }
                }
                HorizontalDivider(color = Color(0xFFEEEEEE))
            }
            item {
                Spacer(Modifier.height(12.dp))
                if (uid == null) {
                    PrimaryButton(L.t("saveNext"), Modifier.fillMaxWidth()) { save(true) }
                    TextButton(onClick = { Pending.record = null; Nav.replace(Scr.Scan(examId, false)) }, modifier = Modifier.fillMaxWidth()) {
                        Text(L.t("discard"), color = Bad)
                    }
                } else {
                    PrimaryButton(L.t("save"), Modifier.fillMaxWidth()) { save(false) }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
    if (askDelete) ConfirmDialog(L.t("delete"), L.t("confirmDelete"), L.t("delete"), onDismiss = { askDelete = false }) {
        Repo.deleteRecord(examId, original.uid); Nav.back()
    }
}

@Suppress("unused")
private fun boxBg(m: Modifier) = m.background(Color.White)
