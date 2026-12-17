package com.omrgrader.app.ui

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.compose.animation.core.FastOutLinearInEasing
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** Space every page leaves at the bottom so its last item is not hidden by the bar. */
val NAV_SPACE = 118.dp
private val NavGray = Color(0xFF9AA0A6)
private val NavInk = Color(0xFF477A6D)

// ---------------------------------------------------------------- thin outline icons (24×24 line art)
private fun lineIcon(name: String, vararg d: String, width: Float = 1.6f): ImageVector {
    val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    d.forEach { b.addPath(addPathNodes(it), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
    return b.build()
}
private val HOME = arrayOf("M3.5 10.5 12 3.5l8.5 7", "M5.5 9v11h13V9", "M10 20v-5.5h4V20")
private val EXAM = arrayOf("M6 3h8.5L19 7.5V21H6z", "M14 3v5h5", "M9 12h1.5M12.5 12H16", "M9 16h1.5M12.5 16H16")
private val SCAN = arrayOf("M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8", "M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8", "M20 16v2.5a1.5 1.5 0 0 1-1.5 1.5H16", "M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16", "M4 12h16")
private val CAP = arrayOf("M2 9.5 12 5l10 4.5-10 4.5z", "M6 11.4V16c0 1.5 2.7 3 6 3s6-1.5 6-3v-4.6", "M22 9.5v5.5")
private val MORE = arrayOf("M4 4h6.5v6.5H4z", "M13.5 4H20v6.5h-6.5z", "M4 13.5h6.5V20H4z", "M13.5 13.5H20V20h-6.5z")

private class NavTab(val key: String, val outline: ImageVector, val filled: ImageVector) {
    val label: String get() = L.t(key)
}
private val TABS = listOf(
    NavTab("tabHome", lineIcon("home", *HOME), lineIcon("homeA", *HOME, width = 2f)),
    NavTab("tabExams", lineIcon("exam", *EXAM), lineIcon("examA", *EXAM, width = 2f)),
    NavTab("tabScan", lineIcon("scan", *SCAN), lineIcon("scanA", *SCAN, width = 2f)),
    NavTab("students", lineIcon("cap", *CAP), lineIcon("capA", *CAP, width = 2f)),
    NavTab("tabMore", lineIcon("more", *MORE), lineIcon("moreA", *MORE, width = 2f))
)
const val TAB_HOME = 0
const val TAB_EXAMS = 1
const val TAB_SCAN = 2
const val TAB_STUDENTS = 3
const val TAB_MORE = 4

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private val NAV_TOP = 24.dp          // space above the bar line for the part of the circle that sticks out
private val NAV_SIDE = 12.dp
private val CIRCLE_R = 25.dp         // selected round button
private val GAP = 6.dp               // ring of background between the button and the bar
private val SINK = 8.dp              // button centre sits this far below the bar line
private val SelectedRing = Color(0xFFF5B82E)

private fun tabCenter(w: Float, side: Float, p: Float, rtl: Boolean): Float {
    val tabW = (w - 2 * side) / 5f
    return if (rtl) w - side - (p + 0.5f) * tabW else side + (p + 0.5f) * tabW
}

/**
 * White bar with a round notch that wraps the selected round button (the button sinks into the bar, like the
 * reference). Switching tabs is one continuous spring on the position: the notch and the button glide together,
 * the button breathes slightly with speed and its icon cross-fades — no separate phases, so no pauses.
 */
@Composable
fun AppBottomBar(selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val pos = remember { Animatable(selected.toFloat()) }
    LaunchedEffect(selected) { pos.animateTo(selected.toFloat(), spring(dampingRatio = 0.78f, stiffness = 320f)) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val inset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val barH = 64.dp
    BoxWithConstraints(modifier.fillMaxWidth().height(NAV_TOP + barH + inset)) {
        val wPx = with(density) { maxWidth.toPx() }
        // speed → the button shrinks a little while it travels (0 at rest)
        fun travel(): Float = (abs(pos.velocity) / 9f).coerceIn(0f, 1f)
        Canvas(Modifier.matchParentSize()) {
            val p = pos.value; val t = travel()
            val top = NAV_TOP.toPx(); val w = size.width; val corner = 22.dp.toPx()
            val cx = tabCenter(w, NAV_SIDE.toPx(), p, rtl)
            val cy = top + SINK.toPx() - t * 3.dp.toPx()
            val r = CIRCLE_R.toPx() * (1f - 0.1f * t)
            val rn = r + GAP.toPx()                          // notch radius (circle + gap)
            val dy = top - cy                                // negative: centre is below the line
            val dx = kotlin.math.sqrt((rn * rn - dy * dy).coerceAtLeast(1f))
            val sh = 12.dp.toPx()                            // shoulder that rounds the notch lip
            val lipDeg = Math.toDegrees(kotlin.math.asin((dy / rn).toDouble())).toFloat()   // angle of the lip point (≈ -18°)
            val inDeg = 24f                                  // how far down the arc the shoulder joins
            val aL = 180f - lipDeg - inDeg                   // left join (below the lip), measured clockwise from +x
            val aR = lipDeg + inDeg
            fun ptx(deg: Float) = cx + rn * kotlin.math.cos(Math.toRadians(deg.toDouble())).toFloat()
            fun pty(deg: Float) = cy + rn * kotlin.math.sin(Math.toRadians(deg.toDouble())).toFloat()
            val x0 = cx - dx - sh; val x1 = cx + dx + sh
            val cl = x0.coerceIn(0f, corner); val cr = (w - x1).coerceIn(0f, corner)
            val bar = Path().apply {
                moveTo(0f, top + cl)
                quadraticBezierTo(0f, top, cl, top)
                lineTo(maxOf(x0, cl), top)
                quadraticBezierTo(cx - dx, top, ptx(aL), pty(aL))
                arcTo(androidx.compose.ui.geometry.Rect(cx - rn, cy - rn, cx + rn, cy + rn), aL, -(aL - aR), false)
                quadraticBezierTo(cx + dx, top, minOf(x1, w - cr), top)
                lineTo(w - cr, top)
                quadraticBezierTo(w, top, w, top + cr)
                lineTo(w, size.height); lineTo(0f, size.height); close()
            }
            drawIntoCanvas { c ->
                val paint = Paint().apply { color = Color.White }
                paint.asFrameworkPaint().setShadowLayer(16.dp.toPx(), 0f, (-2).dp.toPx(), 0x22000000)
                c.drawPath(bar, paint)
                val fill = Paint().apply { color = Color.White }
                fill.asFrameworkPaint().setShadowLayer(10.dp.toPx(), 0f, 3.dp.toPx(), SelectedRing.copy(alpha = 0.45f).toArgb())
                c.drawCircle(Offset(cx, cy), r, fill)
            }
            drawCircle(SelectedRing, r - 1.6.dp.toPx(), Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(3.2.dp.toPx()))
        }
        // icon inside the round button: the nearest tab's icon, cross-faded halfway between tabs
        Box(Modifier.matchParentSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
            val near = pos.value.roundToInt().coerceIn(0, TABS.lastIndex)
            Icon(TABS[near].filled, null, tint = NavInk, modifier = Modifier
                .absoluteOffset {
                    val half = 12.dp.toPx(); val t = travel()
                    val cx = tabCenter(wPx, NAV_SIDE.toPx(), pos.value, rtl)
                    IntOffset((cx - half).roundToInt(), (NAV_TOP.toPx() + SINK.toPx() - t * 3.dp.toPx() - half).roundToInt())
                }
                .size(24.dp)
                .graphicsLayer {
                    val f = (1f - abs(pos.value - near) * 2f).coerceIn(0f, 1f)
                    alpha = f; scaleX = 0.6f + 0.4f * f; scaleY = scaleX
                    rotationZ = (pos.value - near) * 60f
                })
        }
        // gray icons + labels; a tab's gray icon fades out as the button passes over it
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(barH + inset).padding(horizontal = NAV_SIDE).padding(bottom = inset)) {
            TABS.forEachIndexed { i, tab ->
                val sel = i == selected
                val labelColor by animateColorAsState(if (sel) NavInk else NavGray, tween(220), label = "lbl")
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, indication = null) { if (!sel) onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom
                ) {
                    Icon(tab.outline, tab.label, tint = NavGray, modifier = Modifier.size(24.dp).graphicsLayer {
                        val d = abs(pos.value - i)
                        alpha = ((d - 0.15f) / 0.5f).coerceIn(0f, 1f)
                        translationY = (1f - alpha) * 10.dp.toPx()
                    })
                    Spacer(Modifier.height(5.dp))
                    Text(tab.label, color = labelColor, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    Spacer(Modifier.height(9.dp))
                }
            }
        }
    }
}
