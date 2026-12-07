package com.expressive.music.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Material 3 Expressive (MD3 Expressive) палитра:
 * глубокие тональные поверхности, выразительные акценты, крупные скругления и смелая типографика.
 */
val Accent = Color(0xFF4BF2A1)
val AccentDim = Color(0xFF1F7A52)
val ExpressiveSecondary = Color(0xFFC5B4FF)
val ExpressiveTertiary = Color(0xFFFFC178)
val ScreenBackground = Color(0xFF0A0B0F)
val SurfaceElevated = Color(0xFF1C1F2B)
val SurfaceMuted = Color(0xFF13151E)
val OutlineFaint = Color(0xFF2B3042)
val TextSecondary = Color(0xFFA0A5B8)
val GradientStart = Color(0xFF1A3D32)
val GradientEnd = Color(0xFF0A0B0F)

private val ExpressiveColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF002113),
    primaryContainer = Color(0xFF0F3B29),
    onPrimaryContainer = Color(0xFF96FFD0),
    secondary = ExpressiveSecondary,
    onSecondary = Color(0xFF251A4A),
    secondaryContainer = Color(0xFF34285E),
    onSecondaryContainer = Color(0xFFE9E2FF),
    tertiary = ExpressiveTertiary,
    onTertiary = Color(0xFF382000),
    background = ScreenBackground,
    onBackground = Color(0xFFF4F6FA),
    surface = SurfaceMuted,
    onSurface = Color(0xFFF4F6FA),
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = Color(0xFFC0C5D6),
    surfaceContainerLowest = Color(0xFF07080B),
    surfaceContainerLow = Color(0xFF11131B),
    surfaceContainer = Color(0xFF171A24),
    surfaceContainerHigh = Color(0xFF1E2230),
    surfaceContainerHighest = Color(0xFF262B3C),
    outline = OutlineFaint,
    outlineVariant = Color(0xFF202433),
    error = Color(0xFFFF6E7A),
    onError = Color(0xFF2D060A),
)

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private val ExpressiveTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
)

@Composable
fun MusicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = ExpressiveColorScheme,
        shapes = ExpressiveShapes,
        typography = ExpressiveTypography,
        content = content,
    )
}
