package com.expressive.music.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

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

private val ExpressiveDarkColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF002113),
    primaryContainer = Color(0xFF113F2C),
    onPrimaryContainer = Color(0xFFA2FFD4),
    secondary = ExpressiveSecondary,
    onSecondary = Color(0xFF291D52),
    secondaryContainer = Color(0xFF392C66),
    onSecondaryContainer = Color(0xFFECE5FF),
    tertiary = ExpressiveTertiary,
    onTertiary = Color(0xFF3E2200),
    tertiaryContainer = Color(0xFF563414),
    onTertiaryContainer = Color(0xFFFFE1C4),
    background = ScreenBackground,
    onBackground = Color(0xFFF3F5FA),
    surface = Color(0xFF0F1219),
    onSurface = Color(0xFFF3F5FA),
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = Color(0xFFBDC3D6),
    surfaceContainerLowest = Color(0xFF090B0F),
    surfaceContainerLow = Color(0xFF141720),
    surfaceContainer = Color(0xFF191D28),
    surfaceContainerHigh = Color(0xFF212634),
    surfaceContainerHighest = Color(0xFF2A3042),
    outline = Color(0xFF43495E),
    outlineVariant = OutlineFaint,
    error = Color(0xFFFF7A85),
    onError = Color(0xFF38070C),
    errorContainer = Color(0xFF5C151D),
    onErrorContainer = Color(0xFFFFD9DC),
)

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
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else {
        ExpressiveDarkColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ExpressiveShapes,
        typography = ExpressiveTypography,
        content = content,
    )
}
