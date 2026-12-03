package app.lifecache.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private val DarkScheme = darkColorScheme(
    primary = DarkTokens.direct,
    onPrimary = DarkTokens.onAccent,
    primaryContainer = DarkTokens.surfaceHigh,
    onPrimaryContainer = DarkTokens.textPrimary,
    secondary = DarkTokens.inferred,
    onSecondary = DarkTokens.onAccent,
    secondaryContainer = DarkTokens.surfaceHigh,
    onSecondaryContainer = DarkTokens.textPrimary,
    tertiary = DarkTokens.conflict,
    onTertiary = DarkTokens.onAccent,
    error = DarkTokens.conflict,
    onError = DarkTokens.onAccent,
    background = DarkTokens.background,
    onBackground = DarkTokens.textPrimary,
    surface = DarkTokens.background,
    onSurface = DarkTokens.textPrimary,
    surfaceVariant = DarkTokens.surfaceHigh,
    onSurfaceVariant = DarkTokens.textSecondary,
    surfaceContainerLowest = DarkTokens.background,
    surfaceContainerLow = DarkTokens.surface,
    surfaceContainer = DarkTokens.surface,
    surfaceContainerHigh = DarkTokens.surfaceHigh,
    surfaceContainerHighest = DarkTokens.surfaceHigh,
    outline = DarkTokens.outline,
    outlineVariant = DarkTokens.outline,
)

private val LightScheme = lightColorScheme(
    primary = LightTokens.direct,
    onPrimary = LightTokens.onAccent,
    primaryContainer = LightTokens.surfaceHigh,
    onPrimaryContainer = LightTokens.textPrimary,
    secondary = LightTokens.inferred,
    onSecondary = LightTokens.onAccent,
    secondaryContainer = LightTokens.surfaceHigh,
    onSecondaryContainer = LightTokens.textPrimary,
    tertiary = LightTokens.conflict,
    onTertiary = LightTokens.onAccent,
    error = LightTokens.conflict,
    onError = LightTokens.onAccent,
    background = LightTokens.background,
    onBackground = LightTokens.textPrimary,
    surface = LightTokens.background,
    onSurface = LightTokens.textPrimary,
    surfaceVariant = LightTokens.surfaceHigh,
    onSurfaceVariant = LightTokens.textSecondary,
    surfaceContainerLowest = LightTokens.background,
    surfaceContainerLow = LightTokens.surface,
    surfaceContainer = LightTokens.surface,
    surfaceContainerHigh = LightTokens.surfaceHigh,
    surfaceContainerHighest = LightTokens.surfaceHigh,
    outline = LightTokens.outline,
    outlineVariant = LightTokens.outline,
)

val LocalLifeCacheColors = staticCompositionLocalOf { DarkLifeCacheColors }

/** Dark-first theme. No dynamic color: the evidence colors carry meaning and must stay fixed. */
@Composable
fun LifeCacheTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val extra = if (darkTheme) DarkLifeCacheColors else LightLifeCacheColors
    CompositionLocalProvider(LocalLifeCacheColors provides extra) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = LifeCacheTypography,
            shapes = LifeCacheShapes,
            content = content,
        )
    }
}

object LifeCacheTheme {
    val colors: LifeCacheColors
        @Composable @ReadOnlyComposable
        get() = LocalLifeCacheColors.current
}
