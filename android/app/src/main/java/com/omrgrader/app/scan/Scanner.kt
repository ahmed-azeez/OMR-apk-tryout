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
    /** per bubble (page.bubbles order): [ink fraction, p90 darkness, mean darkness] */
    val features: Array<DoubleArray> = emptyArray(),
    /** per bubble: refined centre x, y and radius in [base] pixel coordinates */
    val centres: Array<DoubleArray> = emptyArray(),
    /** downscaled grayscale frame used to draw the overlay (caller releases) */
    val base: Mat? = null,
    val markerPts: Array<DoubleArray> = emptyArray(),
)

class Decision(
    val answers: Map<Int, List<Int>>,
    val status: Map<Int, String>,
    val studentId: String,
    val idOk: Boolean,
    val states: List<String>,     // per bubble: empty | erased | unsure | mark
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

        // ---- locate + measure bubbles -------------------------------------------------
        val ysM = Geo.markerRows.map { Geo.rowY(it) }
        val lx = page.linesX
        val n = page.bubbles.size
        val feats = Array(n) { DoubleArray(3) }
        val cents = Array(n) { DoubleArray(3) }
        val ringC = DoubleArray(n)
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
            val R = Geo.BUBBLE_R * pxPerMm
            val m = measure(px, W, H, x, y, R)
            feats[i][0] = m[0]; feats[i][1] = m[1]; feats[i][2] = m[2]
            ringC[i] = m[3]; cents[i][0] = m[4]; cents[i][1] = m[5]; cents[i][2] = R
        }

        // alignment check: unmarked bubbles must show their printed ring
        var nEmpty = 0; var ringOk = 0
        for (i in 0 until n) if (feats[i][0] < 0.03) { nEmpty++; if (ringC[i] > 12) ringOk++ }
        if (nEmpty >= 10 && ringOk.toDouble() / nEmpty < 0.75)
            return ScanResult(false, "retake", markersFound = nFound, markersExpected = ref.size)

        val d = decide(page, feats)
        // small base image for the overlay (drawn once the caller has the final decision)
        val sc = 1200.0 / max(gray.cols(), gray.rows())
        val base = Mat()
        Imgproc.resize(gray, base, Size(gray.cols() * sc, gray.rows() * sc), 0.0, 0.0, Imgproc.INTER_AREA)
        val scaledC = Array(n) { doubleArrayOf(cents[it][0] * sc, cents[it][1] * sc, cents[it][2] * sc) }
        val scaledM = Array(pts.size) { doubleArrayOf(pts[it][0] * sc, pts[it][1] * sc) }
        val overlay = if (wantOverlay) renderOverlay(base, scaledC, scaledM, d.states) else null
        return ScanResult(true, "", d.answers, d.status, d.studentId, d.idOk, nFound, ref.size, overlay,
            feats, scaledC, base, scaledM)
    }

    // ------------------------------------------------------------------ bubble measurement
    private const val INK_T = 0.25          // pixel >= 25 % darker than the surrounding paper = ink
    private const val N_RING = 32
    private val COS = DoubleArray(N_RING) { cos(it * 2 * Math.PI / N_RING) }
    private val SIN = DoubleArray(N_RING) { sin(it * 2 * Math.PI / N_RING) }

    private fun ringMean(px: ByteArray, W: Int, H: Int, cx: Double, cy: Double, rad: Double): Double {
        var s = 0
        for (a in 0 until N_RING) {
            val x = (cx + rad * COS[a]).toInt().coerceIn(0, W - 1)
            val y = (cy + rad * SIN[a]).toInt().coerceIn(0, H - 1)
            s += px[y * W + x].toInt() and 0xFF
        }
        return s.toDouble() / N_RING
    }

    /**
     * Re-centre on the printed ring (search +-3 px), then measure the ink inside it.
     * returns [ink fraction, p90 darkness, mean darkness, ring contrast, cx, cy]
     */
    private fun measure(px: ByteArray, W: Int, H: Int, cx0: Double, cy0: Double, R: Double): DoubleArray {
        var best = -1e9; var bx = cx0; var by = cy0
        for (dy in -3..3) for (dx in -3..3) {
            val x = cx0 + dx; val y = cy0 + dy
            val on = minOf(ringMean(px, W, H, x, y, R * 0.94), ringMean(px, W, H, x, y, R), ringMean(px, W, H, x, y, R * 1.06))
            val off = 0.5 * (ringMean(px, W, H, x, y, R * 0.62) + ringMean(px, W, H, x, y, R * 1.42))
            val c = off - on - 0.4 * (abs(dx) + abs(dy))
            if (c > best) { best = c; bx = x; by = y }
        }
        if (best < 10) { bx = cx0; by = cy0 }
        val r = 0.70 * R
        val x0 = max(0, kotlin.math.floor(bx - r).toInt()); val x1 = min(W - 1, ceil(bx + r).toInt())
        val y0 = max(0, kotlin.math.floor(by - r).toInt()); val y1 = min(H - 1, ceil(by + r).toInt())
        val vals = ArrayList<Double>((x1 - x0 + 1) * (y1 - y0 + 1))
        for (y in y0..y1) for (x in x0..x1) {
            val ddx = x - bx; val ddy = y - by
            if (ddx * ddx + ddy * ddy <= r * r) vals.add(1.0 - (px[y * W + x].toInt() and 0xFF) / 255.0)
        }
        if (vals.isEmpty()) return doubleArrayOf(0.0, 0.0, 0.0, best, bx, by)
        var ink = 0; var sum = 0.0
        for (v in vals) { if (v >= INK_T) ink++; sum += v }
        vals.sort()
        val p90 = vals[min(vals.size - 1, (0.9 * vals.size).toInt())]
        return doubleArrayOf(ink.toDouble() / vals.size, p90, sum / vals.size, best, bx, by)
    }

    // ------------------------------------------------------------------ decision rules (see docs/SHEET_SPEC.md)
    private const val MARK_INK = 0.10      // >= 10 % of the interior inked -> a mark (tick, dot, cross, fill ...)
    private const val UNSURE_INK = 0.04    // 4-10 % -> ask
    private const val ERASED_REL = 0.40    // much fainter than this student's own marks -> erasure
    private const val FAINT_REL = 0.62     // 0.40-0.62 of the student's mark darkness -> ask
    private const val DOMINANT = 0.45
    private const val STRAY = 0.30

    private fun state(f: DoubleArray, ref: Double): String {
        val ink = f[0]
        if (ink < UNSURE_INK) return "empty"
        val rel = f[1] / ref
        if (rel < ERASED_REL) return if (ink < MARK_INK) "erased" else "unsure"
        if (ink >= MARK_INK && rel >= FAINT_REL) return "mark"
        return "unsure"
    }

    fun decide(page: SheetPage, feats: Array<DoubleArray>): Decision {
        val marksP90 = feats.filter { it[0] >= MARK_INK }.map { it[1] }.sorted()
        val ref = if (marksP90.isNotEmpty()) marksP90[marksP90.size / 2] else 0.6
        val states = feats.map { state(it, ref) }
        val groups = LinkedHashMap<Pair<Char, Int>, MutableList<Int>>()   // -> bubble indices
        page.bubbles.forEachIndexed { i, bb -> groups.getOrPut(bb.kind to bb.key) { mutableListOf() }.add(i) }
        val answers = sortedMapOf<Int, List<Int>>()
        val status = sortedMapOf<Int, String>()
        val idDigits = sortedMapOf<Int, Pair<List<Int>, String>>()
        for ((key, idxs) in groups) {
            val marked = idxs.filter { states[it] == "mark" }
            val unsure = idxs.any { states[it] == "unsure" }
            var ans = marked.map { page.bubbles[it].opt }.sorted()
            val st: String = when {
                marked.isEmpty() -> if (unsure) "review" else "blank"
                marked.size == 1 -> if (unsure) "review" else "ok"
                else -> {
                    val top = marked.maxBy { feats[it][0] }
                    val others = marked.filter { it != top }.map { feats[it][0] }
                    val mo = others.max()
                    if (feats[top][0] >= DOMINANT && mo < STRAY && mo < 0.5 * feats[top][0]) {
                        ans = listOf(page.bubbles[top].opt); "review"     // clear answer + small extra mark: keep, ask
                    } else "multi"
                }
            }
            if (key.first == 'q') { answers[key.second] = ans; status[key.second] = st }
            else idDigits[key.second] = ans to st
        }
        val sid = idDigits.values.joinToString("") { (mk, _) -> if (mk.size == 1) mk[0].toString() else "?" }
        val idOk = idDigits.values.all { it.second == "ok" }
        return Decision(answers, status, sid, idOk, states)
    }

    /** Average the measurements of several frames of the same page. */
    fun average(frames: List<Array<DoubleArray>>): Array<DoubleArray> {
        val n = frames[0].size
        return Array(n) { i -> DoubleArray(3) { j -> frames.sumOf { it[i][j] } / frames.size } }
    }

    fun renderOverlay(base: Mat, centres: Array<DoubleArray>, markers: Array<DoubleArray>, states: List<String>): Bitmap {
        val rgba = Mat()
        Imgproc.cvtColor(base, rgba, Imgproc.COLOR_GRAY2RGBA)
        for (p in markers) Imgproc.drawMarker(rgba, Point(p[0], p[1]), Scalar(38.0, 64.0, 122.0, 255.0), Imgproc.MARKER_CROSS, 12, 2)
        for (i in centres.indices) {
            val c = centres[i]
            val (col, th) = when (states[i]) {
                "mark" -> Scalar(0.0, 170.0, 80.0, 255.0) to 3
                "unsure" -> Scalar(255.0, 150.0, 0.0, 255.0) to 3
                "erased" -> Scalar(150.0, 150.0, 150.0, 255.0) to 1
                else -> Scalar(220.0, 70.0, 70.0, 255.0) to 1
            }
            Imgproc.circle(rgba, Point(c[0], c[1]), c[2].roundToInt(), col, th)
        }
        val bmp = Bitmap.createBitmap(rgba.cols(), rgba.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(rgba, bmp)
        rgba.release()
        return bmp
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
