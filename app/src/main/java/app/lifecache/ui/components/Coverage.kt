package app.lifecache.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lifecache.R
import app.lifecache.domain.model.TimeRange
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing

enum class SourceStatus { ACTIVE, NEEDS_PERMISSION, NEEDS_IMPORT, DEMO, UNSUPPORTED, OFF }

/** Status with icon and text, never color alone. */
@Composable
fun StatusChip(status: SourceStatus, modifier: Modifier = Modifier) {
    val colors = LifeCacheTheme.colors
    val (icon, text, color) = when (status) {
        SourceStatus.ACTIVE -> Triple(Icons.Outlined.CheckCircle, stringResource(R.string.status_active), colors.direct)
        SourceStatus.NEEDS_PERMISSION -> Triple(Icons.Outlined.Lock, stringResource(R.string.status_needs_permission), colors.conflict)
        SourceStatus.NEEDS_IMPORT -> Triple(Icons.Outlined.FileUpload, stringResource(R.string.status_needs_import), colors.textSecondary)
        SourceStatus.DEMO -> Triple(Icons.Outlined.Science, stringResource(R.string.status_demo), colors.inferred)
        SourceStatus.UNSUPPORTED -> Triple(Icons.Outlined.Block, stringResource(R.string.status_unsupported), colors.textSecondary)
        SourceStatus.OFF -> Triple(Icons.Outlined.PauseCircle, stringResource(R.string.status_off), colors.textSecondary)
    }
    ChipShell(
        icon = icon, text = text, color = color,
        modifier = modifier.border(Spacing.hairline, color.copy(alpha = 0.5f), MaterialTheme.shapes.extraLarge),
    )
}

private val HatchSpacing = 6.dp
private val HatchStroke = 1.5.dp

/** Diagonal hatch in the "unknown" color: used wherever there is no evidence. */
fun DrawScope.drawHatch(color: Color, topLeft: Offset, size: Size, spacing: Float, stroke: Float) {
    clipRect(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height) {
        var x = topLeft.x - size.height
        while (x < topLeft.x + size.width) {
            drawLine(color, Offset(x, topLeft.y + size.height), Offset(x + size.height, topLeft.y), strokeWidth = stroke)
            x += spacing
        }
    }
}

@Composable
fun HatchedBox(modifier: Modifier = Modifier, color: Color = LifeCacheTheme.colors.unknown) {
    Box(
        modifier
            .clip(MaterialTheme.shapes.small)
            .border(Spacing.hairline, color, MaterialTheme.shapes.small),
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawHatch(color, Offset.Zero, size, HatchSpacing.toPx(), HatchStroke.toPx())
        }
    }
}

/**
 * The signature element: one bar for [range]. Teal (solid) where direct evidence exists,
 * violet (dashed edge) where inferred, hatched gray where nothing is known.
 */
@Composable
fun CoverageBar(
    range: TimeRange,
    direct: List<TimeRange>,
    inferred: List<TimeRange>,
    unknown: List<TimeRange>,
    modifier: Modifier = Modifier,
    height: Dp = 14.dp,
) {
    val colors = LifeCacheTheme.colors
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val minutes = { list: List<TimeRange> -> list.sumOf { it.durationMs } / MS_PER_MIN }
    val description = stringResource(
        R.string.cd_coverage, minutes(direct).toInt(), minutes(inferred).toInt(), minutes(unknown).toInt(),
    )
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(MaterialTheme.shapes.extraSmall)
            .semantics { contentDescription = description },
    ) {
        drawRect(track)
        val span = (range.endMs - range.startMs).coerceAtLeast(1L).toFloat()
        fun x(ms: Long) = ((ms.coerceIn(range.startMs, range.endMs) - range.startMs) / span) * size.width
        unknown.forEach {
            val left = x(it.startMs)
            drawHatch(colors.unknown, Offset(left, 0f), Size(x(it.endMs) - left, size.height), HatchSpacing.toPx(), HatchStroke.toPx())
        }
        inferred.forEach {
            val left = x(it.startMs)
            val w = x(it.endMs) - left
            drawRect(colors.inferred.copy(alpha = INFERRED_ALPHA), Offset(left, 0f), Size(w, size.height))
            val dash = PathEffect.dashPathEffect(floatArrayOf(DASH_PX.dp.toPx(), DASH_PX.dp.toPx()))
            drawLine(colors.inferred, Offset(left, 1f), Offset(left + w, 1f), strokeWidth = 2.dp.toPx(), pathEffect = dash)
            drawLine(colors.inferred, Offset(left, size.height - 1f), Offset(left + w, size.height - 1f), strokeWidth = 2.dp.toPx(), pathEffect = dash)
        }
        direct.forEach {
            val left = x(it.startMs)
            drawRect(colors.direct, Offset(left, 0f), Size(x(it.endMs) - left, size.height))
        }
    }
}

private const val MS_PER_MIN = 60_000L
private const val INFERRED_ALPHA = 0.45f
private const val DASH_PX = 3
