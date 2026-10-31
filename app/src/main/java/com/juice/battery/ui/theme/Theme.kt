package com.juice.battery.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.juice.battery.data.model.ThemeMode

/** The "energy" palette: deep backgrounds and glowing battery colours. */
@Immutable
data class JuiceColors(
    val isDark: Boolean,
    val bgTop: Color,
    val bgBottom: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val outline: Color,
    val track: Color,
    val text: Color,
    val textMuted: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
    val cyan: Color,
    val violet: Color,
    val lime: Color,
    /** How strong ring glows are drawn (lower in light mode). */
    val glow: Float
) {
    /** Green above 50%, amber 20–50%, red below 20%. Always paired with a number and an icon. */
    fun forLevel(level: Int?): Color = when {
        level == null -> textMuted
        level > 50 -> green
        level >= 20 -> amber
        else -> red
    }
}

val DarkJuiceColors = JuiceColors(
    isDark = true,
    bgTop = Color(0xFF0A1020),
    bgBottom = Color(0xFF04060B),
    surface = Color(0xFF0F1626),
    surfaceHigh = Color(0xFF172036),
    outline = Color(0xFF243049),
    track = Color(0xFF1C2740),
    text = Color(0xFFEAF0FF),
    textMuted = Color(0xFF8F9BB8),
    green = Color(0xFF3DFFA0),
    amber = Color(0xFFFFB443),
    red = Color(0xFFFF4D67),
    cyan = Color(0xFF4CD8FF),
    violet = Color(0xFFA98BFF),
    lime = Color(0xFFC8FF3D),
    glow = 1f
)

val LightJuiceColors = JuiceColors(
    isDark = false,
    bgTop = Color(0xFFF4F7FC),
    bgBottom = Color(0xFFE8EDF6),
    surface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFF0F3F9),
    outline = Color(0xFFD5DCE8),
    track = Color(0xFFE2E8F2),
    text = Color(0xFF0D1321),
    textMuted = Color(0xFF5B6680),
    green = Color(0xFF0B9E60),
    amber = Color(0xFFC77700),
    red = Color(0xFFD7263D),
    cyan = Color(0xFF0089B8),
    violet = Color(0xFF6B4BD8),
    lime = Color(0xFF5E8C00),
    glow = 0.45f
)

val LocalJuiceColors = staticCompositionLocalOf { DarkJuiceColors }

object Juice {
    val colors: JuiceColors
        @Composable
        @ReadOnlyComposable
        get() = LocalJuiceColors.current
}

private val JuiceTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-1.5).sp, fontFeatureSettings = "tnum"),
    displaySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.8).sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.6.sp)
)

@Composable
fun isJuiceDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun JuiceTheme(dark: Boolean, content: @Composable () -> Unit) {
    val colors = if (dark) DarkJuiceColors else LightJuiceColors
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.lime,
            onPrimary = Color(0xFF0B1200),
            primaryContainer = Color(0xFF2B3A0A),
            onPrimaryContainer = colors.lime,
            secondary = colors.cyan,
            onSecondary = Color(0xFF00141C),
            tertiary = colors.violet,
            background = colors.bgBottom,
            onBackground = colors.text,
            surface = colors.surface,
            onSurface = colors.text,
            surfaceVariant = colors.surfaceHigh,
            onSurfaceVariant = colors.textMuted,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceHigh,
            surfaceContainerHighest = colors.surfaceHigh,
            outline = colors.outline,
            outlineVariant = colors.track,
            error = colors.red
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF3F6100),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFD9F59A),
            onPrimaryContainer = Color(0xFF142000),
            secondary = colors.cyan,
            onSecondary = Color.White,
            tertiary = colors.violet,
            background = colors.bgBottom,
            onBackground = colors.text,
            surface = colors.surface,
            onSurface = colors.text,
            surfaceVariant = colors.surfaceHigh,
            onSurfaceVariant = colors.textMuted,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceHigh,
            surfaceContainerHighest = colors.surfaceHigh,
            outline = colors.outline,
            outlineVariant = colors.track,
            error = colors.red
        )
    }
    CompositionLocalProvider(LocalJuiceColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = JuiceTypography, content = content)
    }
}

/** Deep gradient background with two soft "energy" glows. */
fun Modifier.juiceBackground(colors: JuiceColors): Modifier = drawBehind {
    drawRect(Brush.verticalGradient(listOf(colors.bgTop, colors.bgBottom)))
    val glowAlpha = if (colors.isDark) 0.16f else 0.10f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(colors.lime.copy(alpha = glowAlpha), Color.Transparent),
            center = Offset(size.width * 0.85f, size.height * 0.08f),
            radius = size.width * 0.75f
        ),
        radius = size.width * 0.75f,
        center = Offset(size.width * 0.85f, size.height * 0.08f)
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(colors.cyan.copy(alpha = glowAlpha * 0.7f), Color.Transparent),
            center = Offset(size.width * 0.1f, size.height * 0.45f),
            radius = size.width * 0.8f
        ),
        radius = size.width * 0.8f,
        center = Offset(size.width * 0.1f, size.height * 0.45f)
    )
}
