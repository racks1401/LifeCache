package app.lifecache.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lifecache.domain.model.SourceType
import app.lifecache.ui.theme.LifeCacheTheme

/**
 * Procedural thumbnail for demo photos and screenshots: a tinted card with a few
 * shapes derived from [seed] and the source icon. No image assets, no network.
 */
@Composable
fun DemoThumbnail(type: SourceType, seed: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val hash = seed.hashCode()
    val accents = listOf(LifeCacheTheme.colors.direct, LifeCacheTheme.colors.inferred, LifeCacheTheme.colors.conflict)
    val accent = accents[Math.floorMod(hash, accents.size)]
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.size(size).clip(MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            drawRect(base)
            drawRect(accent.copy(alpha = TINT_ALPHA))
            val bands = BAND_COUNT
            for (i in 0 until bands) {
                val w = this.size.width * (WIDTH_MIN + ((hash ushr (i * BITS)) and MASK) / MASK.toFloat() * WIDTH_SPREAD)
                val y = this.size.height * (i + 1) / (bands + 1)
                drawRect(accent.copy(alpha = BAND_ALPHA), Offset(this.size.width * MARGIN, y), Size(w, this.size.height * BAND_HEIGHT))
            }
        }
        SourceIcon(type, tint = accent, size = size / 2)
    }
}

private const val TINT_ALPHA = 0.12f
private const val BAND_ALPHA = 0.25f
private const val BAND_COUNT = 3
private const val BITS = 4
private const val MASK = 0xF
private const val WIDTH_MIN = 0.3f
private const val WIDTH_SPREAD = 0.5f
private const val MARGIN = 0.1f
private const val BAND_HEIGHT = 0.08f
