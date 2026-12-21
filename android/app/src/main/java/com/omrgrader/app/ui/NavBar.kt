package com.omrgrader.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Space every tab page leaves at the bottom so its last item is not hidden by the floating bar. */
val NAV_SPACE = 112.dp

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


private val BAR_H = 64.dp
private val BAR_SIDE = 16.dp          // gap between the floating bar and the screen edges
private val BAR_BOTTOM = 12.dp        // gap above the system navigation bar
private val PILL_H = 50.dp          // pill stays 7dp inside the 64dp capsule
private val Idle = Color.White.copy(alpha = 0.62f)

private fun tabCenter(w: Float, p: Float, rtl: Boolean): Float {
    val tabW = w / 5f
    return if (rtl) w - (p + 0.5f) * tabW else (p + 0.5f) * tabW
}

/**
 * Floating ink-blue capsule. A coral pill sits behind the selected tab and glides to the next one on a
 * single spring; while it travels it stretches in the direction of motion and settles back (liquid feel).
 * The selected icon turns white and its label fades in under it; the others stay as soft outlines.
 */
@Composable
fun AppBottomBar(selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val pos = remember { Animatable(selected.toFloat()) }
    LaunchedEffect(selected) { pos.animateTo(selected.toFloat(), spring(dampingRatio = 0.72f, stiffness = 300f)) }
    val rtl = true    // fixed order in both languages: Home always on the right
    val density = LocalDensity.current
    val inset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    Box(modifier.fillMaxWidth().padding(start = BAR_SIDE, end = BAR_SIDE, bottom = inset + BAR_BOTTOM)) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(BAR_H)
                .shadow(18.dp, RoundedCornerShape(BAR_H / 2), ambientColor = BrandDark, spotColor = BrandDark)
                .clip(RoundedCornerShape(BAR_H / 2))          // nothing may draw outside the capsule
        ) {
            Canvas(Modifier.fillMaxWidth().height(BAR_H)) {
                val w = size.width; val h = size.height
                // capsule
                drawRoundRect(Brush.horizontalGradient(listOf(BrandDark, Brand, BrandDark)),
                    cornerRadius = CornerRadius(h / 2, h / 2))
                // sliding coral pill: stretches with speed, leans toward the motion
                val v = pos.velocity
                val t = (abs(v) / 8f).coerceIn(0f, 1f)
                val tabW = w / 5f
                val cx = tabCenter(w, pos.value, rtl)
                val baseW = tabW - 10.dp.toPx()
                val pw = baseW * (1f + 0.35f * t)
                val ph = PILL_H.toPx() * (1f - 0.10f * t)
                val dir = if ((v > 0) xor rtl) 1f else -1f
                val lean = dir * t * 4.dp.toPx()
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color(0xFFFF9474), Accent)),
                    topLeft = Offset(cx - pw / 2 + lean, (h - ph) / 2),
                    size = Size(pw, ph),
                    cornerRadius = CornerRadius(ph / 2, ph / 2)
                )
            }
            Row(Modifier.fillMaxWidth().height(BAR_H)) {
                TABS.forEachIndexed { i, tab ->
                    val sel = i == selected
                    val tint by animateColorAsState(if (sel) Color.White else Idle, tween(220), label = "tint")
                    Column(
                        Modifier.weight(1f).fillMaxHeight()
                            .clickable(remember { MutableInteractionSource() }, indication = null) { if (!sel) onSelect(i) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                    ) {
                        // near = 1 when the pill is on this tab. Unselected icons sit in the centre;
                        // as the pill arrives the icon rises 7dp and the label fades in below it,
                        // so icon + label (36dp) stay centred inside the 50dp pill.
                        Icon(if (sel) tab.filled else tab.outline, tab.label, tint = tint,
                            modifier = Modifier.size(22.dp).graphicsLayer {
                                val near = (1f - abs(pos.value - i)).coerceIn(0f, 1f)
                                translationY = (1f - near) * 7.dp.toPx()
                            })
                        Box(Modifier.height(14.dp), contentAlignment = Alignment.Center) {
                            Text(tab.label, color = Color.White, fontSize = 10.sp, lineHeight = 11.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                modifier = Modifier.graphicsLayer {
                                    alpha = (1f - abs(pos.value - i) * 1.8f).coerceIn(0f, 1f)
                                })
                        }
                    }
                }
            }
        }
    }
    }
}
