package com.omrgrader.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omrgrader.app.data.Repo
import com.omrgrader.app.data.ScanRecord

/** Inner pages, pushed on top of the bottom-bar tabs. */
sealed class Scr {
    data class ExamEdit(val id: String?) : Scr()
    data class ExamHome(val id: String) : Scr()
    data class Key(val id: String) : Scr()
    data class Scan(val id: String, val keyMode: Boolean) : Scr()
    data class Review(val id: String, val uid: String?) : Scr()   // uid == null -> pending scan
    data class Results(val id: String) : Scr()
    data class Analysis(val id: String) : Scr()
    data class SheetPreview(val id: String, val path: String, val copies: Int) : Scr()
}

object Nav {
    var tab by mutableIntStateOf(TAB_HOME)
    val stack = mutableStateListOf<Scr>()
    fun go(s: Scr) { stack.add(s) }
    fun back() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else if (tab != TAB_HOME) tab = TAB_HOME
    }
    fun replace(s: Scr) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex); stack.add(s) }
    fun toTab(t: Int) { stack.clear(); tab = t }
}

/** Result of the latest camera scan, waiting for the review screen. */
object Pending {
    var record: ScanRecord? = null
    var overlay: Bitmap? = null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppRoot() {
    @Suppress("UNUSED_VARIABLE") val v = Repo.version       // recompose on data / language change
    val dir = if (L.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Brand, secondary = Accent, tertiary = Ok, background = Bg, surface = Color.White, onSurface = Ink,
            surfaceContainerHigh = Color.White, surfaceContainer = Color.White, surfaceContainerLow = Color.White,
            surfaceContainerHighest = Bg
        ),
        typography = appTypography()
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides dir) {
            BackHandler(enabled = Nav.stack.isNotEmpty() || Nav.tab != TAB_HOME) { Nav.back() }
            // imePadding: the whole page sits above the keyboard, so the focused field scrolls into view
            Box(Modifier.fillMaxSize().background(Bg).imePadding()) {
                val target: Any = Nav.stack.lastOrNull() ?: Nav.tab
                AnimatedContent(target, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "nav") { t ->
                    when (t) {
                        is Scr.ExamEdit -> ExamEditScreen(t.id)
                        is Scr.ExamHome -> ExamHomeScreen(t.id)
                        is Scr.Key -> KeyScreen(t.id)
                        is Scr.Scan -> ScanScreen(t.id, t.keyMode)
                        is Scr.Review -> ReviewScreen(t.id, t.uid)
                        is Scr.Results -> ResultsScreen(t.id)
                        is Scr.Analysis -> AnalysisScreen(t.id)
                        is Scr.SheetPreview -> SheetPreviewScreen(t.id, t.path, t.copies)
                        TAB_EXAMS -> ExamsScreen()
                        TAB_SCAN -> ScanTabScreen()
                        TAB_STUDENTS -> StudentsScreen()
                        TAB_MORE -> SettingsScreen()
                        else -> HomeScreen()
                    }
                }
                if (Nav.stack.isEmpty() && !WindowInsets.isImeVisible) AppBottomBar(Nav.tab, Modifier.align(Alignment.BottomCenter)) { Nav.tab = it }
            }
        }
    }
}

/** Page header used as Scaffold topBar. Tab pages pass back = false. */
@Composable
fun Bar(title: String, back: Boolean = true, subtitle: String = "", onBack: (() -> Unit)? = null,
        actions: @Composable RowScope.() -> Unit = {}) {
    GradientHeader(title, subtitle = subtitle, onBack = if (back) (onBack ?: { Nav.back() }) else null, trailing = actions)
}

@Composable
fun MenuButton(text: String, icon: ImageVector, enabled: Boolean = true, sub: String = "", onClick: () -> Unit) =
    ActionCard(text, icon, sub, enabled, onClick = onClick)

/**
 * A row of answer bubbles, always left-to-right like the printed sheet. Selected = filled.
 * Bubbles shrink to fit the available width, so 10 options (A-J) always fit on a phone.
 */
@Composable
fun BubbleRow(labels: List<String>, selected: List<Int>, modifier: Modifier = Modifier, ring: Color = Brand,
              enabled: Boolean = true, onTap: (Int) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier) {
            val gap = 5.dp
            val perRow = if (labels.size > 10) 10 else labels.size.coerceAtLeast(1)   // 11-20 options: rows of 10
            val wide = labels.any { it.length > 2 }
            val fit = (maxWidth - gap * (perRow - 1)) / perRow
            val size = minOf(if (wide) 46.dp else 36.dp, fit)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                labels.indices.chunked(perRow).forEach { rowIdx ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        rowIdx.forEach { i ->
                            val lab = labels[i]
                            val on = i in selected
                            Box(
                                Modifier.size(size)
                                    .border(1.5.dp, ring, CircleShape)
                                    .background(if (on) ring else Color.White, CircleShape)
                                    .clickable(enabled = enabled) { onTap(i) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lab, color = if (on) Color.White else ring, fontWeight = FontWeight.Bold,
                                    fontSize = if (size < 30.dp) 11.sp else 13.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One question: number, bubbles, and a trailing item (status / key).
 * Up to 6 options fit on one line; with more the number and trailing item move to a line
 * above and the bubbles get the full width (11-20 options wrap onto rows of 10).
 */
@Composable
fun QuestionLine(q: Int, nOptions: Int, numColor: Color = Ink, trailing: @Composable () -> Unit,
                 bubbles: @Composable (Modifier) -> Unit) {
    if (nOptions <= 6) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$q", Modifier.width(36.dp), fontWeight = FontWeight.Bold, color = numColor)
            bubbles(Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            trailing()
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$q", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = numColor)
                trailing()
            }
            bubbles(Modifier.fillMaxWidth())
        }
    }
}

fun fmt(x: Double, d: Int = 2): String = if (x.isNaN()) "–" else String.format(java.util.Locale.US, "%.${d}f", x)
fun fmtScore(x: Double): String = if (x == Math.floor(x)) x.toLong().toString() else fmt(x, 2)
