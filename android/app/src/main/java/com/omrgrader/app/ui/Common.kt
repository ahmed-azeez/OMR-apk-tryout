@file:OptIn(ExperimentalMaterial3Api::class)

package com.omrgrader.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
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

val Navy = Color(0xFF1E4E79)
val Ok = Color(0xFF2E7D32)
val Warn = Color(0xFFEF6C00)
val Bad = Color(0xFFC62828)

sealed class Scr {
    data object Home : Scr()
    data class ExamEdit(val id: String?) : Scr()
    data class ExamHome(val id: String) : Scr()
    data class Key(val id: String) : Scr()
    data class Scan(val id: String, val keyMode: Boolean) : Scr()
    data class Review(val id: String, val uid: String?) : Scr()   // uid == null -> pending scan
    data class Results(val id: String) : Scr()
    data class Analysis(val id: String) : Scr()
    data object Students : Scr()
    data object Settings : Scr()
}

object Nav {
    val stack = mutableStateListOf<Scr>(Scr.Home)
    fun go(s: Scr) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replace(s: Scr) { if (stack.size > 1) stack.removeAt(stack.lastIndex); stack.add(s) }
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
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Navy, secondary = Color(0xFF3A7CA5), tertiary = Ok)) {
            Surface(color = MaterialTheme.colorScheme.background) {
                BackHandler(enabled = Nav.stack.size > 1) { Nav.back() }
                when (val s = Nav.stack.last()) {
                    Scr.Home -> HomeScreen()
                    is Scr.ExamEdit -> ExamEditScreen(s.id)
                    is Scr.ExamHome -> ExamHomeScreen(s.id)
                    is Scr.Key -> KeyScreen(s.id)
                    is Scr.Scan -> ScanScreen(s.id, s.keyMode)
                    is Scr.Review -> ReviewScreen(s.id, s.uid)
                    is Scr.Results -> ResultsScreen(s.id)
                    is Scr.Analysis -> AnalysisScreen(s.id)
                    Scr.Students -> StudentsScreen()
                    Scr.Settings -> SettingsScreen()
                }
            }
        }
    }
}

@Composable
fun Bar(title: String, back: Boolean = true, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1) },
        navigationIcon = {
            if (back) IconButton(onClick = { Nav.back() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = L.t("back"))
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Navy, titleContentColor = Color.White,
            navigationIconContentColor = Color.White, actionIconContentColor = Color.White
        )
    )
}

@Composable
fun MenuButton(text: String, icon: ImageVector, enabled: Boolean = true, sub: String = "", onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        border = BorderStroke(1.dp, Navy.copy(alpha = 0.4f))
    ) {
        Icon(icon, null, tint = Navy)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(text, fontWeight = FontWeight.Medium)
            if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = Color.Gray)
        }
    }
}

/** A row of answer bubbles, always left-to-right like the printed sheet. */
@Composable
fun BubbleRow(labels: List<String>, selected: List<Int>, ring: Color = Navy, enabled: Boolean = true, onTap: (Int) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { i, lab ->
                val on = i in selected
                Box(
                    Modifier.size(if (lab.length > 2) 44.dp else 34.dp)
                        .border(1.5.dp, ring, CircleShape)
                        .background(if (on) ring else Color.Transparent, CircleShape)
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
