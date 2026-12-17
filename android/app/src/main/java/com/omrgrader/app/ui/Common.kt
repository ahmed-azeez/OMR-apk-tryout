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
import androidx.compose.foundation.layout.Row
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
            Box(Modifier.fillMaxSize().background(Bg)) {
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
                        TAB_EXAMS -> ExamsScreen()
                        TAB_SCAN -> ScanTabScreen()
                        TAB_STUDENTS -> StudentsScreen()
                        TAB_MORE -> SettingsScreen()
                        else -> HomeScreen()
                    }
                }
                if (Nav.stack.isEmpty()) AppBottomBar(Nav.tab, Modifier.align(Alignment.BottomCenter)) { Nav.tab = it }
            }
        }
    }
}

/** Page header used as Scaffold topBar. Tab pages pass back = false. */
@Composable
fun Bar(title: String, back: Boolean = true, subtitle: String = "", actions: @Composable RowScope.() -> Unit = {}) {
    GradientHeader(title, subtitle = subtitle, onBack = if (back) ({ Nav.back() }) else null, trailing = actions)
}

@Composable
fun MenuButton(text: String, icon: ImageVector, enabled: Boolean = true, sub: String = "", onClick: () -> Unit) =
    ActionCard(text, icon, sub, enabled, onClick = onClick)

/** A row of answer bubbles, always left-to-right like the printed sheet. Selected = filled. */
@Composable
fun BubbleRow(labels: List<String>, selected: List<Int>, ring: Color = Brand, enabled: Boolean = true, onTap: (Int) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { i, lab ->
                val on = i in selected
                Box(
                    Modifier.size(if (lab.length > 2) 44.dp else 34.dp)
                        .border(1.5.dp, ring, CircleShape)
                        .background(if (on) ring else Color.White, CircleShape)
                        .clickable(enabled = enabled) { onTap(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(lab, color = if (on) Color.White else ring, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

fun fmt(x: Double, d: Int = 2): String = if (x.isNaN()) "–" else String.format(java.util.Locale.US, "%.${d}f", x)
fun fmtScore(x: Double): String = if (x == Math.floor(x)) x.toLong().toString() else fmt(x, 2)
