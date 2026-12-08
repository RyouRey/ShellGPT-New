package com.suirei.shellgpt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// Sistem desain ShellGPT: satu sumber untuk warna, teks, radius, jarak, dan
// komponen dasar. Layar memakai token ini, bukan angka langsung.
// ---------------------------------------------------------------------------

// Warna
internal val Bg = Color(0xFF171717)          // latar layar
internal val Field = Color(0xFF242424)       // permukaan: kartu, input, menu, panel
internal val Chip = Color(0xFF303030)        // permukaan kedua: tombol netral, chip
internal val Line = Color(0xFF383838)        // garis dan border
internal val TextMain = Color(0xFFECECEC)    // teks utama
internal val Muted = Color(0xFF9A9A9A)       // teks sekunder dan ikon nonaktif
internal val Accent = Color(0xFF4FD1A5)      // aksi utama dan penanda aktif
internal val OnAccent = Color(0xFF0E2A20)    // teks/ikon di atas Accent
internal val Danger = Color(0xFFF28B82)      // error dan aksi berbahaya
internal val GeminiBlue = Color(0xFF8AB4F8)  // label dan aksen Gemini di obrolan grup

/** Radius sudut. */
internal object Radius {
    val sm = 12.dp   // baris daftar, chip kecil
    val md = 18.dp   // gelembung pesan, kotak kode
    val lg = 24.dp   // kartu, panel, input
}

/** Jarak. */
internal object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

/** Ukuran komponen. */
internal object Size {
    val button = 44.dp      // tombol bulat
    val icon = 22.dp        // ikon standar
    val iconSmall = 18.dp   // ikon di dalam tombol berlabel
    val row = 52.dp         // tinggi baris menu
}

private val Sans = FontFamily.Default
internal val Mono = FontFamily.Monospace

/** Skala teks. Gunakan lewat MaterialTheme.typography. */
private val AppTypography = Typography(
    headlineSmall = TextStyle(fontFamily = Sans, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontFamily = Sans, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontFamily = Sans, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = Sans, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontFamily = Sans, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontFamily = Sans, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

private val AppColors = darkColorScheme(
    primary = Accent,
    onPrimary = OnAccent,
    background = Bg,
    onBackground = TextMain,
    surface = Bg,
    onSurface = TextMain,
    onSurfaceVariant = Muted,
    surfaceContainerLowest = Bg,
    surfaceContainerLow = Field,
    surfaceContainer = Field,
    surfaceContainerHigh = Field,
    surfaceContainerHighest = Chip,
    secondaryContainer = Chip,
    onSecondaryContainer = TextMain,
    outline = Line,
    outlineVariant = Line,
    error = Danger,
    onError = Bg,
)

/** Tema aplikasi: dipakai sekali di MainActivity. Menu, panel, dan dialog ikut palet ini. */
@Composable
fun ShellGptTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AppColors, typography = AppTypography, content = content)
}

/** Gaya tombol. */
internal enum class Tone { Primary, Neutral, Ghost }

private fun Tone.container(enabled: Boolean) = when {
    this == Tone.Ghost -> Color.Transparent
    !enabled -> Chip
    this == Tone.Primary -> Accent
    else -> Chip
}

private fun Tone.content(enabled: Boolean) = when {
    !enabled -> Muted
    this == Tone.Primary -> OnAccent
    else -> TextMain
}

/** Tombol bulat berikon, satu ukuran di seluruh aplikasi. */
@Composable
internal fun IconCircleButton(
    icon: ImageVector,
    description: String?,
    onClick: () -> Unit,
    tone: Tone = Tone.Neutral,
    enabled: Boolean = true,
) {
    Box(
        Modifier.size(Size.button).clip(CircleShape).background(tone.container(enabled))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = tone.content(enabled), modifier = Modifier.size(Size.icon))
    }
}

/** Tombol berlabel berbentuk kapsul. */
@Composable
internal fun PillButton(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    tone: Tone = Tone.Primary,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.height(Size.button + 4.dp).clip(CircleShape).background(tone.container(enabled))
            .then(if (tone == Tone.Ghost) Modifier.border(1.dp, Line, CircleShape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.xl),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = tone.content(enabled), modifier = Modifier.size(Size.iconSmall))
            Spacer(Modifier.width(Space.sm))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = tone.content(enabled))
    }
}

/** Logo aplikasi ">_" dalam lingkaran. */
@Composable
internal fun Logo(size: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size.dp).clip(CircleShape).background(Accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Text(">_", color = Accent, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = (size * 0.38f).sp)
    }
}

/** Avatar inisial. */
@Composable
internal fun Avatar(initials: String, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
        Text(initials, color = OnAccent, fontWeight = FontWeight.Bold, fontSize = (size * 0.38f).sp)
    }
}

/** Label kecil berbentuk kapsul, misalnya status atau "tersembunyi". */
@Composable
internal fun Tag(text: String, color: Color = Muted) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = color,
        modifier = Modifier.clip(CircleShape).background(Bg).padding(horizontal = Space.sm, vertical = 3.dp)
    )
}

/** Tiga titik beranimasi: AI sedang menyusun jawaban. */
@Composable
internal fun TypingDots() {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "typing")
    val phase = t.animateFloat(
        initialValue = 0f, targetValue = 3f, label = "phase",
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)
        )
    )
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = Space.sm)) {
        repeat(3) { i ->
            val d = ((phase.value - i + 3f) % 3f)
            val a = if (d < 1f) 1f - d * 0.6f else 0.4f
            Box(Modifier.size(7.dp).alpha(a).clip(CircleShape).background(Muted))
        }
    }
}
