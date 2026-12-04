package app.lifecache.ui.reconstruction

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lifecache.R
import app.lifecache.data.repo.ConflictDetail
import app.lifecache.data.repo.EvidenceDetail
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.pipeline.ConfidenceScorer
import app.lifecache.domain.pipeline.InferenceExplanation
import app.lifecache.ui.components.ConfidenceRing
import app.lifecache.ui.components.DemoThumbnail
import app.lifecache.ui.components.EvidenceChip
import app.lifecache.ui.components.LCCard
import app.lifecache.ui.components.SectionHeader
import app.lifecache.ui.components.SourceIcon
import app.lifecache.ui.components.label
import app.lifecache.ui.days.timeSourceLabel
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing
import app.lifecache.ui.theme.TimeTextStyle
import coil3.compose.AsyncImage
import java.time.ZoneId

private const val MAX_WHY_ROWS = 8
private const val MAX_SIGNAL_CARDS = 12
private val Thumb = 44.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EvidenceSheet(
    detail: EvidenceDetail,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    onRename: (String, Long?) -> Unit,
    onResolve: (ConflictDetail, Feedback) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renaming by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen).padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            Header(detail, zone)
            WhySection(detail)
            if (detail.event.evidenceClass == EvidenceClass.INFERRED || detail.event.ruleId != null) InferenceSection(detail, zone)
            EvidenceSection(detail.signals, zone)
            if (detail.conflicts.isNotEmpty()) ConflictSection(detail.conflicts, zone, onResolve)
            Actions(detail, onConfirm, onReject, onRename = { renaming = true })
        }
    }
    if (renaming) RenameDialog(detail, onDismiss = { renaming = false }) { label, placeId ->
        renaming = false
        onRename(label, placeId)
    }
}

@Composable
private fun Header(d: EvidenceDetail, zone: ZoneId) {
    val e = d.event
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(e.label, style = MaterialTheme.typography.titleLarge)
            val time = if (e.endMs - e.startMs >= MIN_MS) stringResource(R.string.days_time_range, clock(e.startMs, zone), clock(e.endMs, zone)) else clock(e.startMs, zone)
            Text(time, style = TimeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            d.placeLabel?.let { Text(stringResource(R.string.sheet_place, it), style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                EvidenceChip(e.evidenceClass)
                if (e.userConfirmed) Badge(stringResource(R.string.badge_confirmed), LifeCacheTheme.colors.direct)
            }
        }
        ConfidenceRing(e.confidence, e.evidenceClass)
    }
}

@Composable
private fun WhySection(d: EvidenceDetail) {
    val b = ConfidenceScorer.decode(d.event.breakdownJson) ?: return
    SectionHeader(stringResource(R.string.sheet_why))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        val rows = b.signals.sortedByDescending { it.contribution }
        rows.take(MAX_WHY_ROWS).forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SourceIcon(c.source, size = 16.dp)
                Text(stringResource(R.string.why_row, stringResource(c.source.label), c.weight, c.quality, c.contribution), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (rows.size > MAX_WHY_ROWS) Small(pluralStringResource(R.plurals.why_more, rows.size - MAX_WHY_ROWS, rows.size - MAX_WHY_ROWS))
        if (b.rule != null && b.ruleTrust != null && b.cap != null) Small(stringResource(R.string.why_rule, b.base, b.ruleTrust, b.cap))
        if (b.corroborationBonus > 0) Small(stringResource(R.string.why_bonus, b.corroborationBonus))
        if (b.penaltyFactor < 1.0) Small(stringResource(R.string.why_penalty, b.penaltyFactor))
        if (d.event.userConfirmed) Small(stringResource(R.string.why_confirmed, d.event.confidence))
        Text(stringResource(R.string.why_total, d.event.confidence), style = TimeTextStyle)
    }
}

@Composable
private fun InferenceSection(d: EvidenceDetail, zone: ZoneId) {
    val x = InferenceExplanation.decode(d.event.explanation) ?: return
    SectionHeader(stringResource(R.string.sheet_how))
    Text(stringResource(R.string.sheet_rule, x.rule.name.substringBefore('_'), ruleName(x.rule)), style = MaterialTheme.typography.labelLarge)
    x.steps.forEachIndexed { i, step -> Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
    if (d.basisEvents.isNotEmpty() || d.basisSignals.isNotEmpty()) {
        Small(stringResource(R.string.sheet_based_on))
        d.basisEvents.forEach { Small("${clock(it.startMs, zone)}  ${it.label}") }
        d.basisSignals.filter { it.sourceType == SourceType.CALENDAR }.forEach {
            Small("${clock(it.startMs, zone)}  ${stringResource(R.string.planned_entry)}: ${it.title}")
        }
    }
    SectionHeader(stringResource(R.string.sheet_confirm_hint))
    Text(x.confirm, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun EvidenceSection(signals: List<Signal>, zone: ZoneId) {
    if (signals.isEmpty()) return
    SectionHeader(stringResource(R.string.sheet_evidence))
    val (points, others) = signals.partition { it.sourceType == SourceType.LOCATION }
    (others + points.take(2)).take(MAX_SIGNAL_CARDS).forEach { SignalCard(it, zone) }
    if (points.size > 2) Small(pluralStringResource(R.plurals.why_more, points.size - 2, points.size - 2))
}

@Composable
private fun SignalCard(s: Signal, zone: ZoneId) {
    LCCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            when {
                s.sourceType != SourceType.PHOTO && s.sourceType != SourceType.SCREENSHOT -> SourceIcon(s.sourceType, size = 24.dp)
                s.provenance == Provenance.DEMO || s.uri == null -> DemoThumbnail(s.sourceType, s.externalId, size = Thumb)
                else -> AsyncImage(
                    model = s.uri, contentDescription = stringResource(s.sourceType.label), contentScale = ContentScale.Crop,
                    modifier = Modifier.size(Thumb).clip(MaterialTheme.shapes.small),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(s.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                s.text?.takeIf { it.isNotBlank() && it != s.title }?.let {
                    Text(stringResource(R.string.sheet_snippet, it), style = MaterialTheme.typography.bodySmall, maxLines = 3, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    stringResource(R.string.claim_time, clock(s.startMs, zone), stringResource(timeSourceLabel(s.timeSource))),
                    style = TimeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ConflictSection(conflicts: List<ConflictDetail>, zone: ZoneId, onResolve: (ConflictDetail, Feedback) -> Unit) {
    SectionHeader(stringResource(R.string.sheet_conflicts))
    val config = remember { PipelineConfig() }
    conflicts.forEach { c ->
        LCCard(Modifier.fillMaxWidth()) {
            Text(c.contradiction.note, style = MaterialTheme.typography.bodyMedium)
            Badge(resolutionLabel(c.contradiction.resolution), LifeCacheTheme.colors.conflict)
            if (c.contradiction.resolution != Resolution.AUTO) {
                fun score(s: Signal?) = s?.let { config.weight(it.sourceType) * config.quality(it.timeSource) } ?: 0.0
                val claims = listOf(Triple(R.string.claim_a, c.a, null as String?), Triple(R.string.claim_b, c.b, c.bEvent?.label))
                    .sortedByDescending { score(it.second) }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    claims.forEach { (title, signal, eventLabel) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
                            Text(eventLabel ?: signal?.title.orEmpty(), style = MaterialTheme.typography.bodySmall)
                            signal?.let {
                                Text(
                                    stringResource(R.string.claim_time, clock(it.startMs, zone), stringResource(timeSourceLabel(it.timeSource))),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedButton(onClick = { onResolve(c, Feedback.TRUST_A) }, modifier = Modifier.weight(1f).heightIn(min = Spacing.minTouch)) { Text(stringResource(R.string.trust_a)) }
                    OutlinedButton(onClick = { onResolve(c, Feedback.TRUST_B) }, modifier = Modifier.weight(1f).heightIn(min = Spacing.minTouch)) { Text(stringResource(R.string.trust_b)) }
                }
                OutlinedButton(onClick = { onResolve(c, Feedback.KEEP_BOTH) }, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) { Text(stringResource(R.string.keep_both)) }
            }
        }
    }
}

@Composable
private fun Actions(d: EvidenceDetail, onConfirm: () -> Unit, onReject: () -> Unit, onRename: () -> Unit) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        if (!d.event.userConfirmed) {
            Button(onClick = onConfirm, modifier = Modifier.weight(1f).heightIn(min = Spacing.minTouch)) { Text(stringResource(R.string.action_confirm)) }
        }
        OutlinedButton(onClick = onReject, modifier = Modifier.weight(1f).heightIn(min = Spacing.minTouch)) { Text(stringResource(R.string.action_not_right)) }
        OutlinedButton(onClick = onRename, modifier = Modifier.weight(1f).heightIn(min = Spacing.minTouch)) { Text(stringResource(R.string.action_rename)) }
    }
}

@Composable
private fun RenameDialog(d: EvidenceDetail, onDismiss: () -> Unit, onSave: (String, Long?) -> Unit) {
    var text by remember { mutableStateOf(d.placeLabel ?: d.event.label) }
    var place by remember { mutableStateOf(d.event.placeId != null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
                if (d.event.placeId != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = place, onCheckedChange = { place = it })
                        Text(stringResource(R.string.rename_place))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim(), if (place) d.event.placeId else null) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Small(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private const val MIN_MS = 60_000L
