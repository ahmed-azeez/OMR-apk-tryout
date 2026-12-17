package com.omrgrader.app.scan

import android.graphics.Bitmap
import com.omrgrader.app.sheet.Geo
import com.omrgrader.app.sheet.SheetPage
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.QRCodeDetector
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class ScanResult(
    val ok: Boolean,
    val message: String = "",
    val answers: Map<Int, List<Int>> = emptyMap(),
    val status: Map<Int, String> = emptyMap(),
    val studentId: String = "",
    val idOk: Boolean = true,
    val markersFound: Int = 0,
    val markersExpected: Int = 0,
    val overlay: Bitmap? = null,
)

/**
 * OMR scanning engine: 1:1 port of prototype/detect.py (docs/SHEET_SPEC.md).
 * Input: an 8-bit grayscale Mat of the photo. Never guesses: an unreliable
 * frame returns ok=false ("retake"), an unclear answer gets status "review".
 */
object Scanner {
    private const val WORK = 2000.0

    fun readQr(gray: Mat): String = try {
        QRCodeDetector().detectAndDecode(gray) ?: ""
    } catch (e: Throwable) { "" }

    private class Cand(val x: Double, val y: Double, val area: Double)

    private fun candidates(gray: Mat): List<Cand> {
        val bw = Mat()
        Imgproc.adaptiveThreshold(gray, bw, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY_INV, 51, 15.0)
        val contours = ArrayList<MatOfPoint>()
        val hier = Mat()
        Imgproc.findContours(bw, contours, hier, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        val out = ArrayList<Cand>()
        for (c in contours) {
            val a = Imgproc.contourArea(c)
            if (a < 40) continue
            val r = Imgproc.boundingRect(c)
            val ar = r.width.toDouble() / r.height
            if (ar <= 0.6 || ar >= 1.6) continue
            val pts = c.toArray()
            val hullIdx = MatOfInt()
            Imgproc.convexHull(c, hullIdx)
            val hullPts = hullIdx.toArray().map { pts[it] }
            val ha = Imgproc.contourArea(MatOfPoint(*hullPts.toTypedArray()))
            if (ha <= 0 || a / ha < 0.9) continue
            val c2 = MatOfPoint2f(*pts)
            val rr = Imgproc.minAreaRect(c2)
            val ra = rr.size.width * rr.size.height
            if (ra <= 0 || a / ra < 0.85) continue
            val per = Imgproc.arcLength(c2, true)
            if (4 * Math.PI * a / (per * per) > 0.86) continue
            val roi = bw.submat(r)
            if (Core.countNonZero(roi).toDouble() / (r.width * r.height) < 0.6) continue
            val m = Imgproc.moments(c)
            if (m.m00 == 0.0) continue
            out.add(Cand(m.m10 / m.m00, m.m01 / m.m00, a))
        }
        bw.release(); hier.release()
        return out
    }

    private fun project(h: DoubleArray, x: Double, y: Double): DoubleArray {
        val w = h[6] * x + h[7] * y + h[8]
        return doubleArrayOf((h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w)
    }

    private fun matToH(m: Mat): DoubleArray? {
        if (m.empty()) return null
        return DoubleArray(9) { m.get(it / 3, it % 3)[0] }
    }

    private fun match(proj: Array<DoubleArray>, c: List<Cand>, tol: Double): IntArray = IntArray(proj.size) { i ->
        var best = -1
        var bd = tol
        for (j in c.indices) {
            val d = hypot(proj[i][0] - c[j].x, proj[i][1] - c[j].y)
            if (d < bd) { bd = d; best = j }
        }
        best
    }

    fun scan(input: Mat, page: SheetPage, wantOverlay: Boolean = true): ScanResult {
        val s = WORK / max(input.rows(), input.cols())
        val gray = Mat()
        Imgproc.resize(input, gray, Size(input.cols() * s, input.rows() * s), 0.0, 0.0,
            if (s < 1) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC)
        try {
            return scanGray(gray, page, wantOverlay)
        } finally {
            gray.release()
        }
    }

    private fun scanGray(gray: Mat, page: SheetPage, wantOverlay: Boolean): ScanResult {
        // ---- marker candidates (dominant size cluster) ------------------------
        var cands = candidates(gray)
        if (cands.size < 4) return ScanResult(false, "no markers")
        val markers = page.markers()
        val ref = markers.map { doubleArrayOf(it.first, it.second) }
        val nLines = page.linesX.size
        val nBands = Geo.markerRows.size
        fun idx(li: Int, k: Int) = li * nBands + k

        val la = cands.map { ln(it.area) }
        val lo0 = la.min(); val hi0 = la.max()
        val bins = IntArray(20)
        val bw = if (hi0 > lo0) (hi0 - lo0) / 20 else 1.0
        for (v in la) bins[min(19, ((v - lo0) / bw).toInt())]++
        val b = bins.indices.maxBy { bins[it] }
        val centre = exp(lo0 + (b + 0.5) * bw)
        cands = cands.filter { it.area > centre * 0.55 && it.area < centre * 1.8 }
        if (cands.size < 4) return ScanResult(false, "too few markers", markersExpected = ref.size)

        // ---- corner hypotheses --------------------------------------------------
        val cornerIdx = intArrayOf(idx(0, 0), idx(nLines - 1, 0), idx(0, nBands - 1), idx(nLines - 1, nBands - 1))
        val keys = listOf<(Cand) -> Double>({ it.x + it.y }, { -it.x + it.y }, { it.x - it.y }, { -it.x - it.y })
        val tops = keys.map { k -> cands.indices.sortedBy { k(cands[it]) }.take(6) }
        val tol = Geo.P * (sqrt(centre) / Geo.MARKER) * 0.45
        val src = MatOfPoint2f(*cornerIdx.map { Point(ref[it][0], ref[it][1]) }.toTypedArray())
        var bestScore = -1e9
        var bestH: DoubleArray? = null
        for (a in tops[0]) for (b2 in tops[1]) for (c in tops[2]) for (d in tops[3]) {
            if (setOf(a, b2, c, d).size < 4) continue
            val dst = MatOfPoint2f(*listOf(a, b2, c, d).map { Point(cands[it].x, cands[it].y) }.toTypedArray())
            val hm = Imgproc.getPerspectiveTransform(src, dst)
            val h = matToH(hm) ?: continue
            hm.release(); dst.release()
            val proj = Array(ref.size) { project(h, ref[it][0], ref[it][1]) }
            val m = match(proj, cands, tol)
            val n = m.count { it >= 0 }
            val used = m.filter { it >= 0 }.toSet().size
            val score = n - 0.5 * (cands.size - used)
            if (score > bestScore) { bestScore = score; bestH = h }
        }
        var h = bestH ?: return ScanResult(false, "sheet not found", markersExpected = ref.size)
        run {
            val proj = Array(ref.size) { project(h, ref[it][0], ref[it][1]) }
            val n = match(proj, cands, tol).count { it >= 0 }
            if (n < 0.6 * ref.size) return ScanResult(false, "sheet not found", markersFound = n, markersExpected = ref.size)
        }
        // refit on all matches
        repeat(2) {
            val proj = Array(ref.size) { project(h, ref[it][0], ref[it][1]) }
            val m = match(proj, cands, tol)
            val sel = m.indices.filter { m[it] >= 0 }
            if (sel.size >= 4) {
                val s1 = MatOfPoint2f(*sel.map { Point(ref[it][0], ref[it][1]) }.toTypedArray())
                val d1 = MatOfPoint2f(*sel.map { Point(cands[m[it]].x, cands[m[it]].y) }.toTypedArray())
                val hm = Calib3d.findHomography(s1, d1, Calib3d.RANSAC, tol * 0.5)
                matToH(hm)?.let { h = it }
                hm.release()
            }
        }
        val proj = Array(ref.size) { project(h, ref[it][0], ref[it][1]) }
        val m = match(proj, cands, tol * 0.8)
        val found = BooleanArray(ref.size) { m[it] >= 0 }
        val pts = Array(ref.size) { if (found[it]) doubleArrayOf(cands[m[it]].x, cands[m[it]].y) else proj[it].copyOf() }
        val nFound = found.count { it }
        val cornersOk = cornerIdx.all { found[it] } || nFound >= 0.92 * ref.size
        if (nFound < 0.85 * ref.size || !cornersOk)
            return ScanResult(false, "retake", markersFound = nFound, markersExpected = ref.size)
        // missing markers: projection + residual of nearest found neighbours
        val foundIdx = ref.indices.filter { found[it] }
        for (i in ref.indices) if (!found[i]) {
            val nn = foundIdx.sortedBy { hypot(ref[it][0] - ref[i][0], ref[it][1] - ref[i][1]) }.take(4)
            var sx = 0.0; var sy = 0.0; var sw = 0.0
            for (j in nn) {
                val w = 1.0 / (hypot(ref[j][0] - ref[i][0], ref[j][1] - ref[i][1]) + 1e-3)
                sx += (pts[j][0] - proj[j][0]) * w; sy += (pts[j][1] - proj[j][1]) * w; sw += w
            }
            if (sw > 0) { pts[i][0] = proj[i][0] + sx / sw; pts[i][1] = proj[i][1] + sy / sw }
        }

        // ---- illumination flattening ---------------------------------------------
        val small = Mat()
        Imgproc.resize(gray, small, Size(), 0.25, 0.25, Imgproc.INTER_AREA)
        val bg = Mat()
        Imgproc.morphologyEx(small, bg, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(15.0, 15.0)))
        Imgproc.GaussianBlur(bg, bg, Size(0.0, 0.0), 5.0)
        val bgFull = Mat()
        Imgproc.resize(bg, bgFull, gray.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        Core.max(bgFull, Scalar(1.0), bgFull)
        val flat = Mat()
        Core.divide(gray, bgFull, flat, 255.0)
        small.release(); bg.release(); bgFull.release()
        val W = flat.cols(); val H = flat.rows()
        val px = ByteArray(W * H)
        flat.get(0, 0, px)
        flat.release()
        fun at(x: Int, y: Int): Int = px[y.coerceIn(0, H - 1) * W + x.coerceIn(0, W - 1)].toInt() and 0xFF

        // ---- sample bubbles ---------------------------------------------------------
        val ysM = Geo.markerRows.map { Geo.rowY(it) }
        val lx = page.linesX
        val n = page.bubbles.size
        val vals = DoubleArray(n)
        val cx = DoubleArray(n); val cy = DoubleArray(n); val cr = DoubleArray(n)
        page.bubbles.forEachIndexed { i, bb ->
            val li = bb.strip
            val k = min(bb.row / Geo.MARKER_EVERY, nBands - 2)
            val c00 = pts[idx(li, k)]; val c10 = pts[idx(li + 1, k)]
            val c01 = pts[idx(li, k + 1)]; val c11 = pts[idx(li + 1, k + 1)]
            val u = (bb.x - lx[li]) / (lx[li + 1] - lx[li])
            val v = (bb.y - ysM[k]) / (ysM[k + 1] - ysM[k])
            val x = (1 - u) * (1 - v) * c00[0] + u * (1 - v) * c10[0] + (1 - u) * v * c01[0] + u * v * c11[0]
            val y = (1 - u) * (1 - v) * c00[1] + u * (1 - v) * c10[1] + (1 - u) * v * c01[1] + u * v * c11[1]
            val pxPerMm = hypot(c01[0] - c00[0], c01[1] - c00[1]) / (ysM[k + 1] - ysM[k])
            val r = Geo.BUBBLE_R * pxPerMm * 0.62
            val R = ceil(r).toInt() + 1
            val x0 = x.roundToInt(); val y0 = y.roundToInt()
            var sum = 0.0; var cnt = 0
            for (dy in -R..R) for (dx in -R..R) {
                val xx = x0 + dx; val yy = y0 + dy
                if (xx < 0 || yy < 0 || xx >= W || yy >= H) continue
                if ((xx - x) * (xx - x) + (yy - y) * (yy - y) <= r * r) { sum += at(xx, yy); cnt++ }
            }
            vals[i] = if (cnt > 0) 1.0 - sum / cnt / 255.0 else 0.0
            cx[i] = x; cy[i] = y; cr[i] = r
        }

        // ---- decide ------------------------------------------------------------------
        var T = (otsu(vals) / 255.0).coerceIn(0.30, 0.55)
        if ((vals.maxOrNull() ?: 0.0) < 0.30) T = 0.40
        val marks = vals.filter { it >= T }.sorted()
        val F = if (marks.isNotEmpty()) marks[marks.size / 2] else 0.7
        T = max(T, 0.5 * F)
        val lo = 0.33 * F; val hi = 0.68 * F

        // alignment check on empty bubbles
        var ringOk = 0; var nEmpty = 0
        for (i in 0 until n) {
            if (vals[i] > lo) continue
            val R0 = cr[i] / 0.62
            fun ring(kk: Double): Double {
                var s = 0.0
                for (a in 0 until 24) {
                    val ang = a * 2 * Math.PI / 24
                    s += at((cx[i] + kk * R0 * cos(ang)).toInt(), (cy[i] + kk * R0 * sin(ang)).toInt())
                }
                return s / 24
            }
            val on = minOf(ring(0.95), ring(1.0), ring(1.05))
            val off = (ring(0.6) + ring(1.45)) / 2
            nEmpty++
            if (off - on > 12) ringOk++
        }
        val alignment = ringOk.toDouble() / max(nEmpty, 1)
        if (nEmpty >= 10 && alignment < 0.8)
            return ScanResult(false, "retake", markersFound = nFound, markersExpected = ref.size)

        val groups = LinkedHashMap<Pair<Char, Int>, MutableList<Pair<Int, Double>>>()
        page.bubbles.forEachIndexed { i, bb -> groups.getOrPut(bb.kind to bb.key) { mutableListOf() }.add(bb.opt to vals[i]) }
        val answers = sortedMapOf<Int, List<Int>>()
        val status = sortedMapOf<Int, String>()
        val idDigits = sortedMapOf<Int, Pair<List<Int>, String>>()
        for ((key, lst) in groups) {
            val marked = lst.filter { it.second >= T }.map { it.first }
            val unsure = lst.any { it.second > lo && it.second < hi }
            val st = when {
                unsure -> "review"
                marked.isEmpty() -> "blank"
                marked.size > 1 -> "multi"
                else -> "ok"
            }
            if (key.first == 'q') { answers[key.second] = marked; status[key.second] = st }
            else idDigits[key.second] = marked to st
        }
        val sid = idDigits.values.joinToString("") { (mk, _) -> if (mk.size == 1) mk[0].toString() else "?" }
        val idOk = idDigits.values.all { it.second == "ok" }

        var overlay: Bitmap? = null
        if (wantOverlay) {
            val rgba = Mat()
            Imgproc.cvtColor(gray, rgba, Imgproc.COLOR_GRAY2RGBA)
            for (p in pts) Imgproc.drawMarker(rgba, Point(p[0], p[1]), Scalar(30.0, 90.0, 255.0, 255.0), Imgproc.MARKER_CROSS, 18, 3)
            for (i in 0 until n) {
                val on = vals[i] >= T
                val col = when {
                    vals[i] > lo && vals[i] < hi -> Scalar(255.0, 160.0, 0.0, 255.0)
                    on -> Scalar(0.0, 190.0, 0.0, 255.0)
                    else -> Scalar(220.0, 60.0, 60.0, 255.0)
                }
                Imgproc.circle(rgba, Point(cx[i], cy[i]), (cr[i] / 0.62).toInt(), col, if (on) 3 else 1)
            }
            val sc = 1200.0 / max(rgba.cols(), rgba.rows())
            val small2 = Mat()
            Imgproc.resize(rgba, small2, Size(rgba.cols() * sc, rgba.rows() * sc), 0.0, 0.0, Imgproc.INTER_AREA)
            overlay = Bitmap.createBitmap(small2.cols(), small2.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(small2, overlay)
            rgba.release(); small2.release()
        }
        return ScanResult(true, "", answers, status, sid, idOk, nFound, ref.size, overlay)
    }

    /** Otsu threshold (0..255) on values in 0..1 */
    private fun otsu(v: DoubleArray): Double {
        val hist = IntArray(256)
        for (x in v) hist[(x * 255).coerceIn(0.0, 255.0).toInt()]++
        val total = v.size
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i].toDouble()
        var sumB = 0.0; var wB = 0; var best = 0.0; var thr = 0
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t * hist[t].toDouble()
            val mB = sumB / wB; val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; thr = t }
        }
        return thr.toDouble()
    }

    /** Build a gray Mat from the Y plane of a camera frame. */
    fun yPlaneToMat(data: ByteArray, width: Int, height: Int, rotation: Int): Mat {
        val m = Mat(height, width, CvType.CV_8UC1)
        m.put(0, 0, data)
        if (rotation == 0) return m
        val r = Mat()
        when (rotation) {
            90 -> Core.rotate(m, r, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(m, r, Core.ROTATE_180)
            270 -> Core.rotate(m, r, Core.ROTATE_90_COUNTERCLOCKWISE)
            else -> { m.copyTo(r) }
        }
        m.release()
        return r
    }

    @Suppress("unused")
    private fun unused(x: Double) = abs(x)
}
