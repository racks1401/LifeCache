package app.lifecache.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Raw tokens from CLAUDE.md section 9. Use roles (MaterialTheme / LifeCacheTheme.colors), not these, in UI code. */
internal object DarkTokens {
    val background = Color(0xFF0B0F14)
    val surface = Color(0xFF121821)
    val surfaceHigh = Color(0xFF1A2230)
    val outline = Color(0xFF2A3446)
    val textPrimary = Color(0xFFE8EDF4)
    val textSecondary = Color(0xFF93A1B5)
    val direct = Color(0xFF3DD6A6)
    val inferred = Color(0xFFB79CFF)
    val conflict = Color(0xFFFF7A59)
    val unknown = Color(0xFF5B6678)
    val onAccent = Color(0xFF0B0F14)
}

/** Light theme: same roles, accents darkened to keep >= 4.5:1 text contrast on the light surfaces. */
internal object LightTokens {
    val background = Color(0xFFF6F8FB)
    val surface = Color(0xFFFFFFFF)
    val surfaceHigh = Color(0xFFEAEFF5)
    val outline = Color(0xFFC9D2DE)
    val textPrimary = Color(0xFF0E141B)
    val textSecondary = Color(0xFF4A5668)
    val direct = Color(0xFF0B7556)
    val inferred = Color(0xFF6A47D1)
    val conflict = Color(0xFFB5401F)
    val unknown = Color(0xFF677285)
    val onAccent = Color(0xFFFFFFFF)
}

/** LifeCache-specific roles that Material 3 has no slot for. */
@Immutable
data class LifeCacheColors(
    val direct: Color,
    val inferred: Color,
    val conflict: Color,
    val unknown: Color,
    val surfaceHigh: Color,
    val textSecondary: Color,
    val onAccent: Color,
    val isDark: Boolean,
)

internal val DarkLifeCacheColors = LifeCacheColors(
    direct = DarkTokens.direct, inferred = DarkTokens.inferred, conflict = DarkTokens.conflict,
    unknown = DarkTokens.unknown, surfaceHigh = DarkTokens.surfaceHigh, textSecondary = DarkTokens.textSecondary,
    onAccent = DarkTokens.onAccent, isDark = true,
)

internal val LightLifeCacheColors = LifeCacheColors(
    direct = LightTokens.direct, inferred = LightTokens.inferred, conflict = LightTokens.conflict,
    unknown = LightTokens.unknown, surfaceHigh = LightTokens.surfaceHigh, textSecondary = LightTokens.textSecondary,
    onAccent = LightTokens.onAccent, isDark = false,
)
