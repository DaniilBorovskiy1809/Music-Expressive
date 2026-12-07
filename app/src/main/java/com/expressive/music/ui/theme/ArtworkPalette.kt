package com.expressive.music.ui.theme

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ArtworkGradient(
    val primary: Color = Color(0xFF1A4D3E),
    val secondary: Color = Color(0xFF102438),
)

/**
 * Извлекает два доминирующих выразительных цвета из обложки трека
 * для пульсирующего градиентного фона плеера и текста песен.
 */
@Composable
fun rememberArtworkGradient(artworkUrl: String?): ArtworkGradient {
    val context = LocalContext.current
    var gradient by remember { mutableStateOf(ArtworkGradient()) }

    LaunchedEffect(artworkUrl) {
        if (artworkUrl.isNullOrBlank()) {
            gradient = ArtworkGradient()
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.Default) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .allowHardware(false)
                    .size(64)
                    .build()
                val result = Coil.imageLoader(context).execute(request) as? SuccessResult
                val bitmap = (result?.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                extractColors(bitmap)
            }.getOrNull()
        }
        if (extracted != null) {
            gradient = extracted
        }
    }

    return gradient
}

private fun extractColors(bitmap: Bitmap): ArtworkGradient {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return ArtworkGradient()

    val buckets = HashMap<Int, LongArray>() // key -> [count, rSum, gSum, bSum, scoreSum]
    val hsv = FloatArray(3)
    val step = ((w * h) / 600).coerceAtLeast(1)

    var idx = 0
    for (y in 0 until h) {
        for (x in 0 until w) {
            if (idx++ % step != 0) continue
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            val sat = hsv[1]
            val value = hsv[2]
            if (value < 0.10f || value > 0.96f) continue

            val hueBucket = ((hsv[0] / 30f).toInt()) % 12
            val weight = (1 + (sat * 12).toInt() + if (value in 0.25f..0.85f) 4 else 1).toLong()
            val entry = buckets.getOrPut(hueBucket) { LongArray(5) }
            entry[0] += 1L
            entry[1] += r.toLong() * weight
            entry[2] += g.toLong() * weight
            entry[3] += b.toLong() * weight
            entry[4] += weight
        }
    }

    if (buckets.isEmpty()) return ArtworkGradient()

    val sorted = buckets.entries.sortedByDescending { it.value[4] }
    val primary = toRichDarkColor(sorted[0].value)
    val secondaryEntry = sorted.drop(1).firstOrNull { kotlin.math.abs(it.key - sorted[0].key) >= 2 }
        ?: sorted.getOrNull(1)
    val secondary = if (secondaryEntry != null) {
        toRichDarkColor(secondaryEntry.value)
    } else {
        Color(
            red = (primary.red * 0.65f).coerceIn(0.05f, 1f),
            green = (primary.green * 0.65f).coerceIn(0.05f, 1f),
            blue = (primary.blue * 0.85f).coerceIn(0.08f, 1f),
        )
    }
    return ArtworkGradient(primary = primary, secondary = secondary)
}

private fun toRichDarkColor(stats: LongArray): Color {
    val totalWeight = stats[4].coerceAtLeast(1L)
    val r = (stats[1] / totalWeight).toInt().coerceIn(0, 255)
    val g = (stats[2] / totalWeight).toInt().coerceIn(0, 255)
    val b = (stats[3] / totalWeight).toInt().coerceIn(0, 255)
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(r, g, b, hsv)
    // Насыщенный, но читаемый оттенок для тёмного фона
    hsv[1] = hsv[1].coerceIn(0.32f, 0.82f)
    hsv[2] = hsv[2].coerceIn(0.28f, 0.62f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}
