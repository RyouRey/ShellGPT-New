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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import kotlin.math.roundToInt
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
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

/** Jenis tampilan. Ketiganya gelap; yang berbeda gaya UI-nya. */
enum class UiStyle(val label: String, val description: String) {
    CLASSIC("ShellGPT", "Tampilan bawaan: datar, abu gelap, aksen hijau mint."),
    EXPRESSIVE("Material 3 Expressive", "Gaya Android terbaru: sudut lebih bulat, warna tonal ungu, teks tebal."),
    IOS("iOS", "Gaya iPhone: latar hitam pekat, biru iOS, gelembung seperti iMessage.")
}

/** Semua token satu tema. */
internal data class Look(
    val bg: Color,          // latar layar
    val field: Color,       // permukaan: kartu, input, menu, panel
    val chip: Color,        // permukaan kedua: tombol netral, chip
    val line: Color,        // garis dan border
    val text: Color,        // teks utama
    val muted: Color,       // teks sekunder dan ikon nonaktif
    val accent: Color,      // aksi utama dan penanda aktif
    val onAccent: Color,    // teks/ikon di atas accent
    val danger: Color,      // error dan aksi berbahaya
    val groq: Color,        // label dan aksen Groq
    val userBubble: Color,  // gelembung pengguna
    val onUserBubble: Color,
    val aiBubble: Color,    // gelembung AI
    val aiBorder: Boolean,  // gelembung AI bergaris
    val radiusSm: Dp,
    val radiusMd: Dp,
    val radiusLg: Dp,
    val button: Dp,
    val typography: Typography,
)

private fun typography(
    family: FontFamily,
    title: FontWeight,
    body: TextUnit,
    headline: TextUnit,
    tight: Boolean = false,
) = Typography(
    headlineSmall = TextStyle(fontFamily = family, fontSize = headline, lineHeight = headline * 1.22f, fontWeight = title,
        letterSpacing = if (tight) (-0.4).sp else 0.sp),
    titleLarge = TextStyle(fontFamily = family, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = title,
        letterSpacing = if (tight) (-0.3).sp else 0.sp),
    titleMedium = TextStyle(fontFamily = family, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = family, fontSize = body, lineHeight = body * 1.45f),
    bodyMedium = TextStyle(fontFamily = family, fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = family, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = family, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontFamily = family, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontFamily = family, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

private val Sans = FontFamily.Default
internal val Mono = FontFamily.Monospace

private val ClassicLook = Look(
    bg = Color(0xFF171717), field = Color(0xFF242424), chip = Color(0xFF303030), line = Color(0xFF383838),
    text = Color(0xFFECECEC), muted = Color(0xFF9A9A9A), accent = Color(0xFF4FD1A5), onAccent = Color(0xFF0E2A20),
    danger = Color(0xFFF28B82), groq = Color(0xFFF2895C),
    userBubble = Color(0xFF4FD1A5).copy(alpha = 0.16f), onUserBubble = Color(0xFFECECEC),
    aiBubble = Color(0xFF242424), aiBorder = true,
    radiusSm = 12.dp, radiusMd = 18.dp, radiusLg = 24.dp, button = 44.dp,
    typography = typography(Sans, FontWeight.Bold, body = 16.sp, headline = 26.sp),
)

// Material 3 Expressive (gelap): palet tonal ungu baseline M3, bentuk lebih bulat, judul lebih tebal dan besar.
private val ExpressiveLook = Look(
    bg = Color(0xFF141218), field = Color(0xFF211F26), chip = Color(0xFF36343B), line = Color(0xFF49454F),
    text = Color(0xFFE6E0E9), muted = Color(0xFFCAC4D0), accent = Color(0xFFD0BCFF), onAccent = Color(0xFF381E72),
    danger = Color(0xFFF2B8B5), groq = Color(0xFFFFB68F),
    userBubble = Color(0xFF4F378B), onUserBubble = Color(0xFFEADDFF),
    aiBubble = Color(0xFF2B2930), aiBorder = false,
    radiusSm = 16.dp, radiusMd = 28.dp, radiusLg = 32.dp, button = 48.dp,
    typography = typography(Sans, FontWeight.ExtraBold, body = 16.sp, headline = 30.sp),
)

// iOS (gelap): warna sistem iOS mode gelap, gelembung iMessage, teks body 17.
private val IosLook = Look(
    bg = Color(0xFF000000), field = Color(0xFF1C1C1E), chip = Color(0xFF2C2C2E), line = Color(0xFF38383A),
    text = Color(0xFFFFFFFF), muted = Color(0xFF8E8E93), accent = Color(0xFF0A84FF), onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFFFF453A), groq = Color(0xFFFF9F0A),
    userBubble = Color(0xFF0A84FF), onUserBubble = Color(0xFFFFFFFF),
    aiBubble = Color(0xFF262628), aiBorder = false,
    radiusSm = 10.dp, radiusMd = 20.dp, radiusLg = 14.dp, button = 40.dp,
    typography = typography(Sans, FontWeight.Bold, body = 17.sp, headline = 28.sp, tight = true),
)

/**
 * Tema aktif. Disimpan di SharedPreferences; perubahan langsung dipakai di seluruh layar karena token
 * di bawah membaca state Compose ini.
 */
object Looks {
    var style by mutableStateOf(UiStyle.CLASSIC)
        private set
    private var prefs: SharedPreferences? = null

    internal val current: Look get() = lookOf(style)

    /** Token tema tertentu, misalnya untuk pratinjau di Pengaturan. */
    internal fun lookOf(value: UiStyle): Look = when (value) {
        UiStyle.CLASSIC -> ClassicLook
        UiStyle.EXPRESSIVE -> ExpressiveLook
        UiStyle.IOS -> IosLook
    }

    fun load(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("shellgpt_ui", Context.MODE_PRIVATE)
        prefs = p
        style = runCatching { UiStyle.valueOf(p.getString("style", null) ?: "CLASSIC") }.getOrDefault(UiStyle.CLASSIC)
    }

    fun select(value: UiStyle) {
        style = value
        prefs?.edit()?.putString("style", value.name)?.apply()
    }
}

// Token warna: layar memakai nama ini, nilainya mengikuti tema aktif.
internal val Bg: Color get() = Looks.current.bg
internal val Field: Color get() = Looks.current.field
internal val Chip: Color get() = Looks.current.chip
internal val Line: Color get() = Looks.current.line
internal val TextMain: Color get() = Looks.current.text
internal val Muted: Color get() = Looks.current.muted
internal val Accent: Color get() = Looks.current.accent
internal val OnAccent: Color get() = Looks.current.onAccent
internal val Danger: Color get() = Looks.current.danger
internal val GroqOrange: Color get() = Looks.current.groq
internal val UserBubble: Color get() = Looks.current.userBubble
internal val OnUserBubble: Color get() = Looks.current.onUserBubble
internal val AiBubble: Color get() = Looks.current.aiBubble
internal val AiBorder: Boolean get() = Looks.current.aiBorder

/** Radius sudut. */
internal object Radius {
    val sm: Dp get() = Looks.current.radiusSm   // baris daftar, chip kecil
    val md: Dp get() = Looks.current.radiusMd   // gelembung pesan, kotak kode
    val lg: Dp get() = Looks.current.radiusLg   // kartu, panel, input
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
    val button: Dp get() = Looks.current.button   // tombol bulat
    val icon = 22.dp        // ikon standar
    val iconSmall = 18.dp   // ikon di dalam tombol berlabel
    val row = 52.dp         // tinggi baris menu
}

/** Tema aplikasi: dipakai sekali di MainActivity. Menu, panel, dan dialog ikut palet tema aktif. */
@Composable
fun ShellGptTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    remember { Looks.load(context.applicationContext) }
    val look = Looks.current
    val colors = darkColorScheme(
        primary = look.accent,
        onPrimary = look.onAccent,
        primaryContainer = look.userBubble,
        onPrimaryContainer = look.onUserBubble,
        background = look.bg,
        onBackground = look.text,
        surface = look.bg,
        onSurface = look.text,
        onSurfaceVariant = look.muted,
        surfaceContainerLowest = look.bg,
        surfaceContainerLow = look.field,
        surfaceContainer = look.field,
        surfaceContainerHigh = look.field,
        surfaceContainerHighest = look.chip,
        secondaryContainer = look.chip,
        onSecondaryContainer = look.text,
        outline = look.line,
        outlineVariant = look.line,
        error = look.danger,
        onError = look.bg,
    )
    MaterialTheme(colorScheme = colors, typography = look.typography, content = content)
}

/** Gaya aktif, untuk komponen yang bentuk atau perilakunya berbeda per tema. */
internal val IsIos: Boolean get() = Looks.style == UiStyle.IOS
internal val IsExpressive: Boolean get() = Looks.style == UiStyle.EXPRESSIVE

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
    // iOS: tombol netral dan polos memakai warna aksen (biru), seperti tombol sistem iOS.
    IsIos -> Accent
    else -> TextMain
}

/**
 * Klik sesuai tema. Bawaan dan Expressive: efek riak Material. iOS: tanpa riak, elemen meredup saat
 * ditekan lalu kembali perlahan, seperti tombol UIKit.
 */
@Composable
internal fun Modifier.tap(
    enabled: Boolean = true,
    role: Role = Role.Button,
    source: MutableInteractionSource? = null,
    onClick: () -> Unit
): Modifier {
    val interaction = source ?: remember { MutableInteractionSource() }
    return if (IsIos) {
        val pressed by interaction.collectIsPressedAsState()
        val dim by animateFloatAsState(
            if (pressed) 0.35f else 1f, tween(if (pressed) 60 else 260), label = "iosPress"
        )
        this.graphicsLayer { alpha = dim }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = role, onClick = onClick)
    } else {
        this.clickable(
            interactionSource = interaction, indication = LocalIndication.current,
            enabled = enabled, role = role, onClick = onClick
        )
    }
}

/**
 * Expressive: saat ditekan, tombol mengecil dengan pegas dan sudutnya berubah bentuk (shape morphing).
 * Mengembalikan skala dan persen sudut.
 */
@Composable
private fun expressiveMorph(source: MutableInteractionSource, restPercent: Float, pressedPercent: Float, pressedScale: Float): Pair<Float, Int> {
    val pressed by source.collectIsPressedAsState()
    val corner by animateFloatAsState(
        if (pressed) pressedPercent else restPercent,
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "morph"
    )
    val scale by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium), label = "squish"
    )
    return scale to corner.roundToInt().coerceIn(0, 50)
}

/** Tombol bulat berikon, satu ukuran per tema. */
@Composable
internal fun IconCircleButton(
    icon: ImageVector,
    description: String?,
    onClick: () -> Unit,
    tone: Tone = Tone.Neutral,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val (scale, corner) = if (IsExpressive) {
        // Tombol utama berbentuk kotak membulat lalu membulat penuh saat ditekan; yang lain sebaliknya.
        if (tone == Tone.Primary) expressiveMorph(source, 32f, 50f, 0.88f) else expressiveMorph(source, 50f, 30f, 0.88f)
    } else 1f to 50
    val shape = RoundedCornerShape(percent = corner)
    Box(
        Modifier.size(Size.button)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape).background(tone.container(enabled))
            .tap(enabled = enabled, source = source, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = tone.content(enabled), modifier = Modifier.size(Size.icon))
    }
}

/** Tombol berlabel. Bawaan: kapsul. Expressive: lebih tinggi dan berubah bentuk saat ditekan. iOS: kotak membulat. */
@Composable
internal fun PillButton(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    tone: Tone = Tone.Primary,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = Space.xl,
) {
    val source = remember { MutableInteractionSource() }
    val (scale, corner) = if (IsExpressive) expressiveMorph(source, 50f, 24f, 0.95f) else 1f to 50
    val shape = if (IsIos) RoundedCornerShape(12.dp) else RoundedCornerShape(percent = corner)
    val height = when {
        IsExpressive -> 56.dp
        IsIos -> 50.dp
        else -> Size.button + 4.dp
    }
    Row(
        modifier.height(height)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape).background(tone.container(enabled))
            .then(if (tone == Tone.Ghost && !IsIos) Modifier.border(1.dp, Line, shape) else Modifier)
            .tap(enabled = enabled, source = source, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = tone.content(enabled), modifier = Modifier.size(Size.iconSmall))
            Spacer(Modifier.width(Space.sm))
        }
        Text(
            text, style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (IsExpressive || IsIos) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = tone.content(enabled), maxLines = 1
        )
    }
}

/** Warna sakelar per tema. iOS: hijau sistem dengan jempol putih, tanpa garis. */
@Composable
internal fun appSwitchColors(): SwitchColors = if (IsIos) {
    SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF30D158), checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0xFF39393D), uncheckedBorderColor = Color.Transparent
    )
} else {
    SwitchDefaults.colors(
        checkedThumbColor = OnAccent, checkedTrackColor = Accent,
        uncheckedThumbColor = Muted, uncheckedTrackColor = Chip, uncheckedBorderColor = Line
    )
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

/**
 * Tanda AI sedang mengetik. Bawaan: tiga titik memudar. Expressive: indikator yang berputar dan berubah
 * bentuk (seperti LoadingIndicator M3 Expressive). iOS: tiga titik abu yang memantul seperti iMessage.
 */
@Composable
internal fun TypingDots() {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "typing")
    if (IsExpressive) {
        val turn = t.animateFloat(
            0f, 360f, label = "turn",
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)
            )
        )
        val morph = t.animateFloat(
            50f, 22f, label = "shape",
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(650, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                androidx.compose.animation.core.RepeatMode.Reverse
            )
        )
        Box(
            Modifier.padding(vertical = Space.xs).size(24.dp)
                .graphicsLayer { rotationZ = turn.value; val k = 0.85f + (50f - morph.value) / 28f * 0.15f; scaleX = k; scaleY = k }
                .clip(RoundedCornerShape(percent = morph.value.roundToInt().coerceIn(0, 50)))
                .background(Accent)
        )
        return
    }
    val phase = t.animateFloat(
        initialValue = 0f, targetValue = 3f, label = "phase",
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(if (IsIos) 1050 else 1200, easing = androidx.compose.animation.core.LinearEasing)
        )
    )
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = Space.sm)) {
        repeat(3) { i ->
            val d = ((phase.value - i + 3f) % 3f)
            val a = if (d < 1f) 1f - d * 0.6f else 0.4f
            val lift = if (IsIos && d < 1f) kotlin.math.sin(d * Math.PI).toFloat() * -4f else 0f
            Box(
                Modifier.size(if (IsIos) 8.dp else 7.dp)
                    .graphicsLayer { translationY = lift * density }
                    .alpha(a).clip(CircleShape).background(Muted)
            )
        }
    }
}
