package com.omrgrader.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omrgrader.app.data.Repo
import com.omrgrader.app.io.Exports
import com.omrgrader.app.sheet.SheetLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Preview of the generated answer-sheet PDF, then share / print / open it. */
@Composable
fun SheetPreviewScreen(id: String, path: String, copies: Int) {
    val e = Repo.exam(id) ?: run { Nav.back(); return }
    val ctx = LocalContext.current
    val file = remember(path) { File(path) }
    val nUnique = remember(e) { SheetLayout.layout(e).size }
    var pages by remember { mutableStateOf<List<Bitmap>?>(null) }
    var totalPages by remember { mutableStateOf(0) }

    LaunchedEffect(path) {
        val (bmps, total) = withContext(Dispatchers.IO) { renderPdf(file, nUnique, 1400) }
        pages = bmps; totalPages = total
    }

    Scaffold(
        topBar = { Bar(L.t("preview"), subtitle = "$copies ${L.t("copiesWord")} · $totalPages ${L.t("pages")}") },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("🖨  " + L.t("print"), Modifier.weight(1f)) { printPdf(ctx, file, e.title.ifBlank { e.id }) }
                    PrimaryButton("⤴  " + L.t("share"), Modifier.weight(1f), color = Brand) {
                        Exports.share(ctx, file, "application/pdf", e.title)
                    }
                }
                Spacer(Modifier.height(6.dp))
                SecondaryButton(L.t("openWith"), Modifier.fillMaxWidth()) { Exports.open(ctx, file, "application/pdf") }
            }
        }
    ) { pad ->
        val list = pages
        if (list == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Brand) }
        } else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Text(L.t("zoomHint"), fontSize = 12.sp, color = Muted)
            }
            itemsIndexed(list) { i, bmp ->
                ZoomablePage(bmp)
                if (nUnique > 1) Text("${L.t("page")} ${i + 1} / $nUnique", fontSize = 12.sp, color = Muted,
                    modifier = Modifier.padding(top = 4.dp))
            }
            if (copies > 1) item {
                Text("+ ${copies - 1} ${L.t("moreCopies")}", fontSize = 13.sp, color = Muted)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoomablePage(bmp: Bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 4f)
        offset = if (scale <= 1f) Offset.Zero else offset + pan
    }
    Box(
        Modifier.fillMaxWidth()
            .shadow(6.dp, RoundedCornerShape(6.dp))
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White)
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                })
            }
            .transformable(state, canPan = { scale > 1f })
    ) {
        Image(bmp.asImageBitmap(), null, contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            })
    }
}

/** Render the first [maxPages] pages; returns bitmaps and the PDF's total page count. */
private fun renderPdf(f: File, maxPages: Int, width: Int): Pair<List<Bitmap>, Int> {
    val out = mutableListOf<Bitmap>()
    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
        PdfRenderer(pfd).use { r ->
            for (i in 0 until minOf(maxPages, r.pageCount)) {
                r.openPage(i).use { p ->
                    val bmp = Bitmap.createBitmap(width, width * p.height / p.width, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    out.add(bmp)
                }
            }
            return out to r.pageCount
        }
    }
}

/** Send the PDF to Android's print system (any connected printer, or "Save as PDF"). */
fun printPdf(ctx: Context, f: File, name: String) {
    val pm = ctx.getSystemService(Context.PRINT_SERVICE) as? PrintManager
    if (pm == null) { Toast.makeText(ctx, L.t("noViewer"), Toast.LENGTH_LONG).show(); return }
    pm.print(name, object : PrintDocumentAdapter() {
        override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?, cancellationSignal: CancellationSignal?,
                              callback: LayoutResultCallback, extras: Bundle?) {
            if (cancellationSignal?.isCanceled == true) { callback.onLayoutCancelled(); return }
            callback.onLayoutFinished(PrintDocumentInfo.Builder("$name.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
        }

        override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal?,
                             callback: WriteResultCallback) {
            try {
                FileInputStream(f).use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (t: Throwable) {
                callback.onWriteFailed(t.message)
            }
        }
    }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
}
