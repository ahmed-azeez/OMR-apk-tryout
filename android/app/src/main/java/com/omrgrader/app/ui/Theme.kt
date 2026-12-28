package com.omrgrader.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omrgrader.app.R

// ------------------------------------------------------------------ palette: ink blue + coral (OMR Grader identity)
val Brand = Color(0xFF26407A)          // ink blue (primary)
val BrandDark = Color(0xFF172A55)
val BrandLight = Color(0xFF3E64B3)
val AccentText = Color(0xFFE2603F)     // coral for text on white
val Accent = Color(0xFFFF7A59)         // coral fill (selected, main buttons)
val Bg = Color(0xFFF3F5FA)
val Ink = Color(0xFF1F2433)
val Muted = Color(0xFF858B9A)
val Line = Color(0xFFE3E7EF)
val SoftBrand = Color(0xFFEAEFF8)
val Ok = Color(0xFF22A06B)
val Warn = Color(0xFFE8A317)
val Bad = Color(0xFFE5484D)
val Info = Color(0xFF7C5CD6)
val HeaderBrush = Brush.linearGradient(listOf(BrandDark, Brand, BrandLight))
val Navy = Brand                      // primary colour used across screens

val Tajawal = FontFamily(
    Font(R.font.tajawal_regular, FontWeight.Normal), Font(R.font.tajawal_medium, FontWeight.Medium),
    Font(R.font.tajawal_bold, FontWeight.SemiBold), Font(R.font.tajawal_bold, FontWeight.Bold),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold)
)

fun appTypography(): Typography {
    val t = Typography(); val f = Tajawal
    return Typography(
        t.displayLarge.copy(fontFamily = f), t.displayMedium.copy(fontFamily = f), t.displaySmall.copy(fontFamily = f),
        t.headlineLarge.copy(fontFamily = f), t.headlineMedium.copy(fontFamily = f), t.headlineSmall.copy(fontFamily = f),
        t.titleLarge.copy(fontFamily = f), t.titleMedium.copy(fontFamily = f), t.titleSmall.copy(fontFamily = f),
        t.bodyLarge.copy(fontFamily = f), t.bodyMedium.copy(fontFamily = f), t.bodySmall.copy(fontFamily = f),
        t.labelLarge.copy(fontFamily = f), t.labelMedium.copy(fontFamily = f), t.labelSmall.copy(fontFamily = f)
    )
}

/**
 * Brand page header: back arrow · small app label · actions, a centred title, optional content,
 * and a light sheet with rounded top corners that the page continues on.
 */
@Composable
fun GradientHeader(
    title: String, subtitle: String = "", top: String = L.t("appName"), onBack: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {}, logo: android.graphics.Bitmap? = null,
    bottom: @Composable ColumnScope.() -> Unit = {},
) {
    Box(Modifier.fillMaxWidth().background(HeaderBrush)) {
    Canvas(Modifier.matchParentSize()) {
        // soft decorative bubbles, a nod to answer-sheet bubbles
        drawCircle(Color.White.copy(alpha = 0.07f), size.width * 0.32f, Offset(size.width * 0.92f, size.height * 0.08f))
        drawCircle(Color.White.copy(alpha = 0.05f), size.width * 0.18f, Offset(size.width * 0.05f, size.height * 0.85f))
        drawCircle(Accent.copy(alpha = 0.22f), size.width * 0.035f, Offset(size.width * 0.80f, size.height * 0.55f))
    }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp).padding(top = 8.dp, bottom = 22.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) IconButton(onClick = onBack, Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("back"), tint = Color.White)
                    }
                }
                // header actions are always white on the blue header
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, content = trailing)
                }
                Text(top, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 96.dp))
            }
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = if (logo != null) 70.dp else 0.dp))
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth())
            }
            bottom()
        }
        Box(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Bg))
    }
    if (logo != null) {
        androidx.compose.foundation.Image(
            logo.asImageBitmap(), null, contentScale = ContentScale.Crop,
            modifier = Modifier.align(AbsoluteAlignment.TopLeft).statusBarsPadding().absolutePadding(left = 18.dp, top = 30.dp)
                .size(64.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(Color.White)
                .border(2.dp, Color.White, CircleShape)
        )
    }
    }
}

@Composable
fun SoftCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, pad: Dp = 16.dp, color: Color = Color.White,
             content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth()
            .shadow(3.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(alpha = 0.06f), spotColor = Color.Black.copy(alpha = 0.08f))
            .clip(RoundedCornerShape(16.dp)).background(color)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad),
        content = content
    )
}

/** Solid coloured tile (teal / amber) with white text. */
@Composable
fun StatTile(value: String, label: String, color: Color, emoji: String, modifier: Modifier = Modifier) {
    Column(modifier.shadow(6.dp, RoundedCornerShape(14.dp), ambientColor = color.copy(alpha = 0.35f), spotColor = color.copy(alpha = 0.35f))
        .clip(RoundedCornerShape(14.dp)).background(color).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 12.sp, color = Color.White.copy(alpha = 0.9f), maxLines = 1, modifier = Modifier.weight(1f))
            Text(emoji, fontSize = 14.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = Ink, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Brand, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.clickable(onClick = onAction).padding(4.dp))
    }
}

@Composable
fun EmptyState(emoji: String, title: String, text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(SoftBrand), contentAlignment = Alignment.Center) { Text(emoji, fontSize = 38.sp) }
        Spacer(Modifier.height(14.dp))
        Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = Ink, textAlign = TextAlign.Center)
        if (text.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(text, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        if (action != null) { Spacer(Modifier.height(16.dp)); PrimaryButton(action, onClick = onAction) }
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, color: Color = Accent, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, color: Color = Brand, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 46.dp), shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.4.dp, color.copy(alpha = 0.5f))) {
        Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/** Accent-when-selected pill chip (Hudoori style). */
@Composable
fun AppChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(text, color = if (selected) Color.White else Ink, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) Accent else Color.White)
            .border(1.dp, if (selected) Accent else Line, RoundedCornerShape(50)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp))
}

@Composable
fun ChipRow(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, l) -> AppChip(l, v == selected) { onSelect(v) } }
    }
}

/** Action row: tinted icon bubble · title/subtitle. */
@Composable
fun ActionCard(text: String, icon: ImageVector, sub: String = "", enabled: Boolean = true, tint: Color = Brand, onClick: () -> Unit) {
    SoftCard(Modifier.padding(vertical = 5.dp), onClick = if (enabled) onClick else null, pad = 14.dp,
        color = if (enabled) Color.White else Color(0xFFF7F7F8)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background((if (enabled) tint else Muted).copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (enabled) tint else Muted, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(text, fontWeight = FontWeight.Bold, color = if (enabled) Ink else Muted)
                if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = if (sub.startsWith("⚠")) Warn else Muted)
            }
            Text(if (L.rtl) "‹" else "›", color = Muted, fontSize = 22.sp)
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, danger: Boolean = true, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = Color.White,
        title = { Text(title, fontWeight = FontWeight.Bold) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm, color = if (danger) Bad else Brand, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("cancel"), color = Muted) } })
}

@Composable
fun BusyOverlay(busy: Boolean) {
    if (busy) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Brand)
            Spacer(Modifier.height(10.dp))
            Text(L.t("working"), fontWeight = FontWeight.SemiBold)
        }
    }
}
