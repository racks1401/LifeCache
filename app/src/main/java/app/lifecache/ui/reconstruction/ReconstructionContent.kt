package app.lifecache.ui.reconstruction

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lifecache.R
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.query.CoverageKind
import app.lifecache.domain.query.QuerySpan
import app.lifecache.domain.query.ReconstructionResult
import app.lifecache.domain.query.TimelineItem
import app.lifecache.ui.components.ConfidencePill
import app.lifecache.ui.components.CoverageBar
import app.lifecache.ui.components.EvidenceChip
import app.lifecache.ui.components.HatchedBox
import app.lifecache.ui.components.LCCard
import app.lifecache.ui.components.SourceIcon
import app.lifecache.ui.components.bandLabel
import app.lifecache.ui.components.evidenceColor
import app.lifecache.ui.components.evidenceOutline
import app.lifecache.ui.components.formatConfidence
import app.lifecache.ui.graph.GraphView
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing
import app.lifecache.ui.theme.TimeTextStyle
import java.time.ZoneId
import kotlin.math.ln

private val RailWidth = 52.dp
private val NodeRadius = 6.dp
private val RailStroke = 2.dp
private val GapBase = 48.dp
private val GapPerLogHour = 18.dp
private const val INFERRED_ALPHA = 0.88f
private const val DASH_ON = 6f
private const val DASH_OFF = 5f

@Composable
fun ReconstructionContent(
    state: ReconstructionUiState,
    onEditSpan: (QuerySpan) -> Unit,
    onView: (ResultView) -> Unit,
    onSelect: (Event) -> Unit,
    modifier: Modifier = Modifier,
    showQueryChip: Boolean = true,
    header: (LazyListScope.() -> Unit)? = null,
    onRetry: () -> Unit = {},
) {
    val zone = ZoneId.of(state.zoneId)
    val result = state.result
    val listState = rememberLazyListState()
    var editing by remember { mutableStateOf(false) }
    val headerCount = (if (header != null) 1 else 0)
    val fixedItems = headerCount + (if (showQueryChip) 1 else 0) + 3

    LaunchedEffect(result?.focusEventId, result?.query) {
        val focus = result?.focusEventId ?: return@LaunchedEffect
        val index = result.items.indexOfFirst { it is TimelineItem.Entry && it.event.id == focus }
        if (index >= 0) listState.animateScrollToItem(fixedItems + index)
    }

    LazyColumn(
        modifier,
        state = listState,
        contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        header?.invoke(this)
        val q = state.query
        if (showQueryChip && q != null) item(key = "query") {
            QueryChips(q, onEdit = { editing = true })
        }
        if (state.failed) item(key = "failed") { FailedCard(onRetry) }
        item(key = "summary") { SummaryCard(result, state.refreshing, zone) }
        item(key = "coverage") { CoverageSection(result) }
        item(key = "toggle") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ResultView.entries.forEachIndexed { i, v ->
                    SegmentedButton(
                        selected = state.view == v,
                        onClick = { onView(v) },
                        shape = SegmentedButtonDefaults.itemShape(i, ResultView.entries.size),
                    ) { Text(stringResource(if (v == ResultView.TIMELINE) R.string.view_timeline else R.string.view_graph)) }
                }
            }
        }
        if (state.view == ResultView.GRAPH) {
            item(key = "graph") { GraphView(state.graph, result?.focusEventId, onSelect) }
        } else if (result != null) {
            items(result.items, key = { keyOf(it) }) { item ->
                when (item) {
                    is TimelineItem.Entry -> EntryRow(item, item.event.id == result.focusEventId, zone, onSelect)
                    is TimelineItem.NoEvidence -> GapRow(item, zone)
                }
            }
        }
    }
    if (editing && state.query != null) {
        EditSpanDialog(state.query.span, onDismiss = { editing = false }, onApply = { editing = false; onEditSpan(it) })
    }
}

private fun keyOf(item: TimelineItem): String = when (item) {
    is TimelineItem.Entry -> "e${item.event.id}"
    is TimelineItem.NoEvidence -> "g${item.startMs}"
}

@Composable
private fun QueryChips(q: app.lifecache.domain.query.ParsedQuery, onEdit: () -> Unit) {
    val text = interpretation(q)
    val description = stringResource(R.string.cd_edit_query, text)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        AssistChip(
            onClick = onEdit,
            label = { Text(text) },
            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
            modifier = Modifier.heightIn(min = Spacing.minTouch).semantics { contentDescription = description },
        )
        if (q.assumptions.isNotEmpty()) {
            AssistChip(onClick = onEdit, label = { Text(stringResource(R.string.assume_today)) }, modifier = Modifier.heightIn(min = Spacing.minTouch))
        }
    }
}

@Composable
private fun SummaryCard(result: ReconstructionResult?, refreshing: Boolean, zone: ZoneId) {
    LCCard(Modifier.fillMaxWidth()) {
        if (result == null) {
            Text(stringResource(R.string.pipeline_running), style = MaterialTheme.typography.bodyMedium)
            return@LCCard
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(summaryHeadline(result), style = MaterialTheme.typography.titleMedium)
                Text(summarySentence(result, zone), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            result.overallConfidence?.let { c ->
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.overall_confidence), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${bandLabel(PipelineConfig().band(c))} ${formatConfidence(c)}", style = TimeTextStyle)
                }
            }
        }
        if (refreshing) Text(stringResource(R.string.pipeline_running), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FailedCard(onRetry: () -> Unit) {
    LCCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pipeline_failed), style = MaterialTheme.typography.bodyMedium, color = LifeCacheTheme.colors.conflict)
        OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = Spacing.minTouch)) { Text(stringResource(R.string.action_retry)) }
    }
}

@Composable
private fun CoverageSection(result: ReconstructionResult?) {
    if (result == null) return
    val segs = result.coverage.segments
    fun of(kind: CoverageKind) = segs.filter { it.kind == kind }.map { TimeRange(it.startMs, it.endMs) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        CoverageBar(result.range, of(CoverageKind.DIRECT), of(CoverageKind.INFERRED), of(CoverageKind.UNKNOWN))
        Text(
            stringResource(R.string.coverage_legend, result.coverage.directMin, result.coverage.inferredMin, result.coverage.unknownMin),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Rail(evidenceClass: EvidenceClass, modifier: Modifier = Modifier) {
    val color = evidenceColor(evidenceClass)
    val background = MaterialTheme.colorScheme.surfaceContainer
    Box(
        modifier.width(RailWidth / 2).fillMaxHeight().drawBehind {
            val x = size.width / 2
            val inferred = evidenceClass == EvidenceClass.INFERRED
            val dash = if (inferred) PathEffect.dashPathEffect(floatArrayOf(DASH_ON, DASH_OFF)) else null
            val nodeY = NodeRadius.toPx() * 3
            drawLine(color.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), RailStroke.toPx(), pathEffect = dash)
            if (inferred) {
                drawCircle(background, NodeRadius.toPx(), Offset(x, nodeY))
                drawCircle(color, NodeRadius.toPx(), Offset(x, nodeY), style = Stroke(RailStroke.toPx(), pathEffect = dash))
            } else {
                drawCircle(color, NodeRadius.toPx(), Offset(x, nodeY))
            }
        },
    )
}

@Composable
private fun EntryRow(entry: TimelineItem.Entry, focused: Boolean, zone: ZoneId, onSelect: (Event) -> Unit) {
    val e = entry.event
    var expanded by rememberSaveable(e.id) { mutableStateOf(true) }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Column(Modifier.width(RailWidth), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clock(e.startMs, zone), style = TimeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Rail(e.evidenceClass, Modifier.weight(1f))
        }
        val color = evidenceColor(e.evidenceClass)
        val outline = when {
            focused -> Modifier.border(2.dp, LifeCacheTheme.colors.direct, MaterialTheme.shapes.medium)
            e.evidenceClass == EvidenceClass.INFERRED -> Modifier.evidenceOutline(e.evidenceClass, color, 12.dp)
            else -> Modifier
        }
        LCCard(
            bordered = !focused && e.evidenceClass == EvidenceClass.DIRECT,
            modifier = Modifier.weight(1f).padding(bottom = Spacing.xs).then(outline)
                .alpha(if (e.evidenceClass == EvidenceClass.INFERRED) INFERRED_ALPHA else 1f),
        ) {
            if (focused) Text(stringResource(R.string.focus_label), style = MaterialTheme.typography.labelSmall, color = LifeCacheTheme.colors.direct)
            EventLine(entry, zone, onSelect, primary = true)
            if (entry.children.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(R.plurals.summary_counts_moments, entry.children.size, entry.children.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { expanded = !expanded }) {
                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                    }
                }
                if (expanded) {
                    entry.children.forEach { child ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(if (child.event.evidenceClass == EvidenceClass.INFERRED) INFERRED_ALPHA else 1f)) {
                            Rail(child.event.evidenceClass)
                            Box(Modifier.weight(1f).padding(vertical = Spacing.xs)) { EventLine(child, zone, onSelect, primary = false) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EventLine(entry: TimelineItem.Entry, zone: ZoneId, onSelect: (Event) -> Unit, primary: Boolean) {
    val e = entry.event
    val time = if (e.endMs - e.startMs >= MIN_RANGE_MS) stringResource(R.string.days_time_range, clock(e.startMs, zone), clock(e.endMs, zone)) else clock(e.startMs, zone)
    val classText = stringResource(if (e.evidenceClass == EvidenceClass.DIRECT) R.string.evidence_direct else R.string.evidence_inferred)
    val description = stringResource(
        R.string.cd_timeline_item, time, e.label, classText,
        stringResource(R.string.cd_confidence, bandLabel(PipelineConfig().band(e.confidence)), formatConfidence(e.confidence)),
    )
    Column(
        Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)
            .clickable(role = Role.Button) { onSelect(e) }
            .clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(time, style = TimeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(e.label, style = if (primary && e.kind == EventKind.EPISODE) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            EvidenceChip(e.evidenceClass)
            ConfidencePill(e.confidence, e.evidenceClass)
        }
        if (entry.sources.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) { entry.sources.forEach { SourceIcon(it, size = 16.dp) } }
        }
        if (entry.duplicatesHidden > 0) {
            Text(
                androidx.compose.ui.res.pluralStringResource(R.plurals.days_duplicates_hidden, entry.duplicatesHidden, entry.duplicatesHidden),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (e.userConfirmed) Badge(stringResource(R.string.badge_confirmed), LifeCacheTheme.colors.direct)
        entry.conflicts.forEach { c ->
            val text = if (c.resolution == Resolution.PENDING) stringResource(R.string.badge_conflict) else "${stringResource(R.string.badge_conflict)}: ${resolutionLabel(c.resolution)}"
            Badge(text, LifeCacheTheme.colors.conflict)
        }
    }
}

@Composable
fun Badge(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier.border(Spacing.hairline, color, MaterialTheme.shapes.small).padding(horizontal = Spacing.s, vertical = 2.dp),
    )
}

@Composable
private fun GapRow(gap: TimelineItem.NoEvidence, zone: ZoneId) {
    val hours = (gap.endMs - gap.startMs) / MS_PER_HOUR.toDouble()
    val height = GapBase + GapPerLogHour * ln(1 + hours).toFloat()
    val description = stringResource(R.string.cd_no_evidence, clock(gap.startMs, zone), clock(gap.endMs, zone))
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Text(clock(gap.startMs, zone), style = TimeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(RailWidth))
        Box(Modifier.weight(1f).height(height)) {
            HatchedBox(Modifier.fillMaxWidth().height(height))
            Column(Modifier.padding(Spacing.m)) {
                Text(stringResource(R.string.no_evidence), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.days_time_range, clock(gap.startMs, zone), clock(gap.endMs, zone)), style = TimeTextStyle)
            }
        }
    }
}

private const val MIN_RANGE_MS = 60_000L
private const val MS_PER_HOUR = 3_600_000L
