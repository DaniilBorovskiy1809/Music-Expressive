package com.expressive.music.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.expressive.music.data.repo.AccentPalette
import com.expressive.music.data.repo.ThemeMode

/**
 * Material Design 3 Expressive palette & tokens:
 * - Tonal surface container hierarchy (lowest -> highest) replacing flat drop-shadows and harsh outlines
 * - Expressive primary / secondary / tertiary accent clusters
 * - Strict M3 corner radius scale (4dp, 8dp, 12dp, 16dp, 28dp)
 * - Emphasized editorial typography scale
 */
val Accent = Color(0xFF4BF2A1)
val AccentDim = Color(0xFF1F7A52)
val ExpressiveSecondary = Color(0xFFCCBFFF)
val ExpressiveTertiary = Color(0xFFFFC58B)
val ScreenBackground = Color(0xFF0C0E13)
val SurfaceElevated = Color(0xFF1E222E)
val SurfaceMuted = Color(0xFF13161F)
val OutlineFaint = Color(0xFF2B3040)
val TextSecondary = Color(0xFF9EA4B8)

private data class AccentColors(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
)

private fun accentColors(palette: AccentPalette, dark: Boolean): AccentColors {
    val base = when (palette) {
        AccentPalette.MINT -> Color(0xFF4BF2A1)
        AccentPalette.LAVENDER -> Color(0xFFCCBFFF)
        AccentPalette.BLUE -> Color(0xFF83B8FF)
        AccentPalette.ORANGE -> Color(0xFFFFB86B)
        AccentPalette.PINK -> Color(0xFFFF9CC8)
        AccentPalette.SAND -> Color(0xFFE8D5A6)
    }
    val secondary = when (palette) {
        AccentPalette.MINT -> Color(0xFFCCBFFF)
        AccentPalette.LAVENDER -> Color(0xFF9DD7FF)
        AccentPalette.BLUE -> Color(0xFFC7A9FF)
        AccentPalette.ORANGE -> Color(0xFFFFD6A1)
        AccentPalette.PINK -> Color(0xFFD9C2FF)
        AccentPalette.SAND -> Color(0xFFB8E0D0)
    }
    val tertiary = when (palette) {
        AccentPalette.MINT -> Color(0xFFFFC58B)
        AccentPalette.LAVENDER -> Color(0xFFFFC58B)
        AccentPalette.BLUE -> Color(0xFFFFC58B)
        AccentPalette.ORANGE -> Color(0xFF9EE8C3)
        AccentPalette.PINK -> Color(0xFFFFD08F)
        AccentPalette.SAND -> Color(0xFFC5C9FF)
    }
    return if (dark) {
        AccentColors(
            primary = base,
            onPrimary = Color(0xFF082116),
            primaryContainer = base.copy(alpha = 0.22f).compositeOver(Color(0xFF151A22)),
            onPrimaryContainer = base,
            secondary = secondary,
            onSecondary = Color(0xFF211B36),
            secondaryContainer = secondary.copy(alpha = 0.20f).compositeOver(Color(0xFF171B25)),
            onSecondaryContainer = secondary,
            tertiary = tertiary,
            onTertiary = Color(0xFF2B1C09),
            tertiaryContainer = tertiary.copy(alpha = 0.20f).compositeOver(Color(0xFF1A1B20)),
            onTertiaryContainer = tertiary,
        )
    } else {
        AccentColors(
            primary = base.copy(alpha = 0.92f).compositeOver(Color(0xFF171A1F)),
            onPrimary = Color.White,
            primaryContainer = base.copy(alpha = 0.30f).compositeOver(Color.White),
            onPrimaryContainer = Color(0xFF102018),
            secondary = secondary.copy(alpha = 0.90f).compositeOver(Color(0xFF1B1D22)),
            onSecondary = Color.White,
            secondaryContainer = secondary.copy(alpha = 0.32f).compositeOver(Color.White),
            onSecondaryContainer = Color(0xFF211B36),
            tertiary = tertiary.copy(alpha = 0.95f).compositeOver(Color(0xFF1B1D22)),
            onTertiary = Color.White,
            tertiaryContainer = tertiary.copy(alpha = 0.34f).compositeOver(Color.White),
            onTertiaryContainer = Color(0xFF2B1C09),
        )
    }
}

private fun expressiveDarkScheme(palette: AccentPalette, pureBlack: Boolean): androidx.compose.material3.ColorScheme {
    val accent = accentColors(palette, dark = true)
    val background = if (pureBlack) Color.Black else ScreenBackground
    val lowest = if (pureBlack) Color.Black else Color(0xFF090B0F)
    val low = if (pureBlack) Color(0xFF070707) else Color(0xFF141720)
    val surface = if (pureBlack) Color(0xFF050505) else Color(0xFF0F1219)
    val container = if (pureBlack) Color(0xFF0F0F0F) else Color(0xFF191D28)
    val high = if (pureBlack) Color(0xFF161616) else Color(0xFF212634)
    val highest = if (pureBlack) Color(0xFF202020) else Color(0xFF2A3042)
    return darkColorScheme(
        primary = accent.primary,
        onPrimary = accent.onPrimary,
        primaryContainer = accent.primaryContainer,
        onPrimaryContainer = accent.onPrimaryContainer,
        secondary = accent.secondary,
        onSecondary = accent.onSecondary,
        secondaryContainer = accent.secondaryContainer,
        onSecondaryContainer = accent.onSecondaryContainer,
        tertiary = accent.tertiary,
        onTertiary = accent.onTertiary,
        tertiaryContainer = accent.tertiaryContainer,
        onTertiaryContainer = accent.onTertiaryContainer,
        background = background,
        onBackground = Color(0xFFF3F5FA),
        surface = surface,
        onSurface = Color(0xFFF3F5FA),
        surfaceVariant = SurfaceElevated,
        onSurfaceVariant = Color(0xFFBDC3D6),
        surfaceContainerLowest = lowest,
        surfaceContainerLow = low,
        surfaceContainer = container,
        surfaceContainerHigh = high,
        surfaceContainerHighest = highest,
        outline = Color(0xFF43495E),
        outlineVariant = OutlineFaint,
        error = Color(0xFFFF7A85),
        onError = Color(0xFF38070C),
        errorContainer = Color(0xFF5C151D),
        onErrorContainer = Color(0xFFFFD9DC),
    )
}

private fun expressiveLightScheme(palette: AccentPalette): androidx.compose.material3.ColorScheme {
    val accent = accentColors(palette, dark = false)
    return lightColorScheme(
        primary = accent.primary,
        onPrimary = accent.onPrimary,
        primaryContainer = accent.primaryContainer,
        onPrimaryContainer = accent.onPrimaryContainer,
        secondary = accent.secondary,
        onSecondary = accent.onSecondary,
        secondaryContainer = accent.secondaryContainer,
        onSecondaryContainer = accent.onSecondaryContainer,
        tertiary = accent.tertiary,
        onTertiary = accent.onTertiary,
        tertiaryContainer = accent.tertiaryContainer,
        onTertiaryContainer = accent.onTertiaryContainer,
        background = Color(0xFFF7F8FA),
        onBackground = Color(0xFF171A1F),
        surface = Color(0xFFFBFBFD),
        onSurface = Color(0xFF171A1F),
        surfaceVariant = Color(0xFFE7E9EF),
        onSurfaceVariant = Color(0xFF454A57),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF2F3F7),
        surfaceContainer = Color(0xFFECEEF3),
        surfaceContainerHigh = Color(0xFFE5E8EE),
        surfaceContainerHighest = Color(0xFFDDE0E7),
        outline = Color(0xFF747987),
        outlineVariant = Color(0xFFCBCED7),
        error = Color(0xFFB3261E),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
    )
}

/**
 * Official Material 3 shape scale: 4dp / 8dp / 12dp / 16dp / 28dp.
 */
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(ExpressiveCorners.ExtraSmall),
    small = RoundedCornerShape(ExpressiveCorners.Small),
    medium = RoundedCornerShape(ExpressiveCorners.Medium),
    large = RoundedCornerShape(ExpressiveCorners.Large),
    extraLarge = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
)

/**
 * M3 Expressive emphasized type scale with editorial display & headline contrast.
 */
private val ExpressiveTypography = Typography(
    displayMedium = TextStyle(
        fontSize = 42.sp,
        lineHeight = 48.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = (-1.0).sp,
    ),
    displaySmall = TextStyle(
        fontSize = 36.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.8).sp,
    ),
    headlineLarge = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.15.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.2.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.3.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
    ),
)

@Composable
fun MusicTheme(
    dynamicColor: Boolean = false,
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPalette: AccentPalette = AccentPalette.MINT,
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark ->
            dynamicDarkColorScheme(context)
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)
        dark -> expressiveDarkScheme(accentPalette, pureBlack)
        else -> expressiveLightScheme(accentPalette)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ExpressiveShapes,
        typography = ExpressiveTypography,
        content = content,
    )
}
