package com.expressive.music.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Official Material Design 3 Expressive motion physics & shape tokens.
 *
 * Spatial springs use gentle damping (0.9f) for natural settle without violent bounce or jitter.
 * Effects springs are critically damped (1.0f) for zero overshoot on color, opacity, and tint.
 */
object ExpressiveMotion {
    // Spatial springs (position, size, corner morph, scale)
    fun <T> fastSpatial(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 1400f)
    fun <T> defaultSpatial(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 700f)
    fun <T> slowSpatial(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 300f)

    // Effects springs (color, alpha, tonal container shifts — critically damped)
    fun <T> fastEffects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 3800f)
    fun <T> defaultEffects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 1600f)
    fun <T> slowEffects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 800f)

    // Official M3 cubic-bezier easings
    val Emphasized = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val Standard = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    // Official M3 duration tokens (ms)
    const val DurationShort2 = 100
    const val DurationShort3 = 150
    const val DurationShort4 = 200
    const val DurationMedium1 = 250
    const val DurationMedium2 = 300
    const val DurationMedium3 = 350
    const val DurationMedium4 = 400
    const val DurationLong1 = 450
    const val DurationLong2 = 500
}

/**
 * Official Material Design 3 corner radius scale & concentric nested corner calculator.
 */
object ExpressiveCorners {
    val None: Dp = 0.dp
    val ExtraSmall: Dp = 4.dp
    val Small: Dp = 8.dp
    val Medium: Dp = 12.dp
    val Large: Dp = 16.dp
    val LargeIncreased: Dp = 20.dp
    val ExtraLarge: Dp = 28.dp
    val ExtraLargeIncreased: Dp = 32.dp
    val ExtraExtraLarge: Dp = 48.dp

    /**
     * Concentric nested corner formula: R_inner = max(minRadius, R_outer - padding).
     */
    fun concentric(outer: Dp, padding: Dp, minRadius: Dp = ExtraSmall): Dp =
        (outer - padding).coerceAtLeast(minRadius)
}

/**
 * 7-sided scalloped cookie shape (from M3 Expressive reference math).
 *
 * ANTI-COOKIE-SPAM RULE:
 * Reserved strictly for isolated accent badges, profile emblems, or a single hero FAB.
 * Never apply to regular buttons, cards, list rows, tabs, or dialogs.
 */
fun scallopedCookieShape(
    lobes: Int = 7,
    innerRatio: Float = 0.84f,
    rounding: Float = 0.35f,
): Shape = GenericShape { size, _ ->
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outerR = minOf(size.width, size.height) * 0.49f
    val innerR = outerR * innerRatio
    val totalPoints = lobes * 2
    val angleStep = (2.0 * PI) / totalPoints

    val xs = FloatArray(totalPoints)
    val ys = FloatArray(totalPoints)
    for (i in 0 until totalPoints) {
        val r = if (i % 2 == 0) outerR else innerR
        val angle = i * angleStep - PI / 2.0
        xs[i] = cx + (r * cos(angle)).toFloat()
        ys[i] = cy + (r * sin(angle)).toFloat()
    }

    moveTo(xs[0], ys[0])
    for (i in 0 until totalPoints) {
        val prev = (i - 1 + totalPoints) % totalPoints
        val next = (i + 1) % totalPoints

        val cp1x = xs[i] + (xs[next] - xs[prev]) * rounding
        val cp1y = ys[i] + (ys[next] - ys[prev]) * rounding
        val cp2x = xs[next] - (xs[next] - xs[i]) * rounding
        val cp2y = ys[next] - (ys[next] - ys[i]) * rounding

        cubicTo(cp1x, cp1y, cp2x, cp2y, xs[next], ys[next])
    }
    close()
}

val HeroCookieShape: Shape = scallopedCookieShape(lobes = 7, innerRatio = 0.84f, rounding = 0.34f)
