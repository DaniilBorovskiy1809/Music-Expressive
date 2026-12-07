package com.expressive.music.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Accent = Color(0xFF31E08B)
val AccentDim = Color(0xFF1E7F57)
val ScreenBackground = Color(0xFF0E0E10)
val SurfaceElevated = Color(0xFF1A1A1D)
val SurfaceMuted = Color(0xFF141416)
val OutlineFaint = Color(0xFF2A2A2E)
val TextSecondary = Color(0xFF9C9CA3)
val GradientStart = Color(0xFF1E3A32)
val GradientEnd = Color(0xFF0E0E10)

private val AppColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF04170F),
    secondary = AccentDim,
    background = ScreenBackground,
    onBackground = Color(0xFFF3F3F5),
    surface = SurfaceMuted,
    onSurface = Color(0xFFF3F3F5),
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = Color(0xFFB6B6BC),
    outline = OutlineFaint,
    outlineVariant = OutlineFaint,
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF200505),
)

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
)

@Composable
fun MusicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // приложение всегда в тёмной теме в стиле стриминговых сервисов
    MaterialTheme(
        colorScheme = AppColors,
        typography = AppTypography,
        content = content,
    )
}
