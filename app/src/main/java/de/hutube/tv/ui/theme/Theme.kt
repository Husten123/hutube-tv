package de.hutube.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import de.hutube.tv.data.ThemeChoice

/** Farben eines Designs. */
@Immutable
data class Palette(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val accent: Color,
    val accentBright: Color,
    val text: Color,
    val textSoft: Color,
    val line: Color,
    /** Neon: markierte Elemente glühen */
    val glow: Boolean,
) {
    val accentBrush: Brush get() = Brush.verticalGradient(listOf(accentBright, accent))
}

/** Neon – wie in HuTube: fast schwarzer Grund, Neonrot mit Glühen. */
val NeonPalette = Palette(
    bg = Color(0xFF050309),
    surface = Color(0xFF0E0811),
    surfaceHigh = Color(0xFF1B0F18),
    accent = Color(0xFFFF1F3D),
    accentBright = Color(0xFFFF4A63),
    text = Color(0xFFF7F3F6),
    textSoft = Color(0xFFB8ACB6),
    line = Color(0xFF3B1621),
    glow = true,
)

/** Schlicht dunkel – ruhig, ohne Glühen. */
val DarkPalette = Palette(
    bg = Color(0xFF111214),
    surface = Color(0xFF1C1D21),
    surfaceHigh = Color(0xFF2A2C31),
    accent = Color(0xFFE53935),
    accentBright = Color(0xFFFF6659),
    text = Color(0xFFF1F1F1),
    textSoft = Color(0xFFA9ABB0),
    line = Color(0xFF34363C),
    glow = false,
)

val LocalPalette = staticCompositionLocalOf { NeonPalette }

private val TvTypography = Typography(
    headlineMedium = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 17.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun HuTubeTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val p = if (choice == ThemeChoice.NEON) NeonPalette else DarkPalette
    val scheme = darkColorScheme(
        primary = p.accent,
        onPrimary = Color.White,
        secondary = p.textSoft,
        background = p.bg,
        onBackground = p.text,
        surface = p.surface,
        onSurface = p.text,
        surfaceVariant = p.surfaceHigh,
        onSurfaceVariant = p.textSoft,
        outline = p.line,
        error = Color(0xFFFF6B6B),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = TvTypography, content = content)
    }
}
