package app.lifecache.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lifecache.R
import app.lifecache.domain.model.ConfidenceBand
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing
import java.util.Locale

private val ChipStroke = 1.dp
private val DashOn = 4.dp
private val DashOff = 3.dp
private const val INFERRED_FILL_ALPHA = 0.10f
private const val DIRECT_FILL_ALPHA = 0.16f

@Composable
fun evidenceColor(evidenceClass: EvidenceClass): Color = when (evidenceClass) {
    EvidenceClass.DIRECT -> LifeCacheTheme.colors.direct
    EvidenceClass.INFERRED -> LifeCacheTheme.colors.inferred
}

/** Draws a solid (DIRECT) or dashed (INFERRED) rounded outline. */
fun Modifier.evidenceOutline(evidenceClass: EvidenceClass, color: Color, radius: Dp, stroke: Dp = ChipStroke): Modifier =
    drawBehind {
        val px = stroke.toPx()
        val effect = if (evidenceClass == EvidenceClass.INFERRED) {
            PathEffect.dashPathEffect(floatArrayOf(DashOn.toPx(), DashOff.toPx()))
        } else {
            null
        }
        drawRoundRect(
            color = color,
            topLeft = androidx.compose.ui.geometry.Offset(px / 2, px / 2),
            size = androidx.compose.ui.geometry.Size(size.width - px, size.height - px),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(width = px, pathEffect = effect),
        )
    }

/** "Direct evidence" (solid, check icon) or "Inferred" (dashed, bulb icon). Never color alone. */
@Composable
fun EvidenceChip(evidenceClass: EvidenceClass, modifier: Modifier = Modifier) {
    val color = evidenceColor(evidenceClass)
    val (icon, text) = when (evidenceClass) {
        EvidenceClass.DIRECT -> Icons.Outlined.CheckCircle to stringResource(R.string.evidence_direct)
        EvidenceClass.INFERRED -> Icons.Outlined.Lightbulb to stringResource(R.string.evidence_inferred)
    }
    val fill = if (evidenceClass == EvidenceClass.DIRECT) DIRECT_FILL_ALPHA else INFERRED_FILL_ALPHA
    ChipShell(
        icon = icon, text = text, color = color,
        modifier = modifier
            .background(color.copy(alpha = fill), MaterialTheme.shapes.small)
            .evidenceOutline(evidenceClass, color, Spacing.s),
    )
}

@Composable
internal fun ChipShell(icon: ImageVector?, text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clearAndSetSemantics { contentDescription = text }
            .padding(horizontal = Spacing.s, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

fun formatConfidence(value: Double): String = String.format(Locale.US, "%.2f", value)

@Composable
fun bandLabel(band: ConfidenceBand): String = stringResource(
    when (band) {
        ConfidenceBand.HIGH -> R.string.confidence_high
        ConfidenceBand.MEDIUM -> R.string.confidence_medium
        ConfidenceBand.LOW -> R.string.confidence_low
    },
)

/** "High 0.82": band text plus number, outlined in the evidence color. */
@Composable
fun ConfidencePill(
    confidence: Double,
    evidenceClass: EvidenceClass,
    modifier: Modifier = Modifier,
    config: PipelineConfig = PipelineConfig(),
) {
    val color = evidenceColor(evidenceClass)
    val band = bandLabel(config.band(confidence))
    val text = "$band ${formatConfidence(confidence)}"
    val description = stringResource(R.string.cd_confidence, band, formatConfidence(confidence))
    ChipShell(
        icon = null, text = text, color = color,
        modifier = modifier
            .clearAndSetSemantics { contentDescription = description }
            .border(ChipStroke, color.copy(alpha = 0.6f), MaterialTheme.shapes.extraLarge),
    )
}

/** A ring filled to [confidence], with the number in the middle. Dashed track for inferred items. */
@Composable
fun ConfidenceRing(
    confidence: Double,
    evidenceClass: EvidenceClass,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    stroke: Dp = 5.dp,
) {
    val color = evidenceColor(evidenceClass)
    val track = MaterialTheme.colorScheme.outline
    val description = stringResource(R.string.cd_confidence, bandLabel(PipelineConfig().band(confidence)), formatConfidence(confidence))
    Box(modifier = modifier.size(size).clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val px = stroke.toPx()
            val inset = px / 2
            val arcSize = androidx.compose.ui.geometry.Size(this.size.width - px, this.size.height - px)
            val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
            val dashed = if (evidenceClass == EvidenceClass.INFERRED) {
                PathEffect.dashPathEffect(floatArrayOf(DashOn.toPx(), DashOff.toPx()))
            } else {
                null
            }
            drawArc(track, 0f, FULL_CIRCLE, false, topLeft, arcSize, style = Stroke(px))
            drawArc(
                color, START_ANGLE, (FULL_CIRCLE * confidence.coerceIn(0.0, 1.0)).toFloat(), false, topLeft, arcSize,
                style = Stroke(px, cap = StrokeCap.Butt, pathEffect = dashed),
            )
        }
        Text(formatConfidence(confidence), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

private const val FULL_CIRCLE = 360f
private const val START_ANGLE = -90f
