package app.lifecache.ui.days

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.R
import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.Meta
import app.lifecache.ui.components.DemoThumbnail
import app.lifecache.ui.components.HatchedBox
import app.lifecache.ui.components.LCCard
import app.lifecache.ui.components.SectionHeader
import app.lifecache.ui.components.SourceIcon
import app.lifecache.ui.components.label
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing
import app.lifecache.ui.theme.TimeTextStyle
import coil3.compose.AsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

private val TimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
private val ShortTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private const val MIN_RANGE_MS = 60_000L
private const val MAX_DOTS = 5
private const val SIGNALS_PER_DOT = 20
private val DotSize = 5.dp
private val ThumbSize = 40.dp

@Composable
fun DaysScreen(viewModel: DaysViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DaysContent(state, viewModel::select, viewModel::setView)
}

@Composable
fun DaysContent(
    state: DaysUiState,
    onSelect: (LocalDate) -> Unit,
    onView: (DaysView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = ZoneId.of(state.zoneId)
    Column(modifier.fillMaxSize()) {
        Text(
            stringResource(R.string.days_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.m),
        )
        DayStrip(state.days, state.selected, onSelect)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.s)) {
            DaysView.entries.forEachIndexed { i, v ->
                SegmentedButton(
                    selected = state.view == v,
                    onClick = { onView(v) },
                    shape = SegmentedButtonDefaults.itemShape(i, DaysView.entries.size),
                ) {
                    Text(stringResource(if (v == DaysView.EVENTS) R.string.days_view_events else R.string.days_view_raw))
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        if (state.groups.isEmpty() && state.events.isEmpty()) {
            EmptyDay()
        } else if (state.view == DaysView.EVENTS) {
            EventList(state.events, zone)
        } else {
            LazyColumn(
                contentPadding = PaddingValues(Spacing.screen),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                state.groups.forEach { group ->
                    item(key = "h-${group.type}") {
                        SectionHeader(stringResource(R.string.days_group, stringResource(group.type.label), group.rows.size))
                    }
                    items(group.rows, key = { it.signal.id }) { row -> SignalCard(row, zone) }
                }
            }
        }
    }
}

@Composable
private fun EventList(events: List<EventRow>, zone: ZoneId) {
    if (events.isEmpty()) {
        Text(
            stringResource(R.string.days_no_events),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(Spacing.screen),
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        items(events, key = { it.id }) { row ->
            LCCard(Modifier.fillMaxWidth()) {
                EventLine(row, zone, nested = false)
                row.children.forEach { child ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(vertical = Spacing.xs))
                    EventLine(child, zone, nested = true)
                }
            }
        }
    }
}

@Composable
private fun EventLine(row: EventRow, zone: ZoneId, nested: Boolean) {
    val fmt = { ms: Long -> Instant.ofEpochMilli(ms).atZone(zone).format(ShortTimeFormat) }
    val time = if (row.endMs - row.startMs >= MIN_RANGE_MS) {
        stringResource(R.string.days_time_range, fmt(row.startMs), fmt(row.endMs))
    } else {
        fmt(row.startMs)
    }
    val confidenceDescription = stringResource(R.string.cd_confidence_value, row.confidence)
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = if (nested) Spacing.l else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(time, style = TimeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                row.label,
                style = if (row.kind == EventKind.EPISODE) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            )
            if (!nested) row.place?.let { Detail(it) }
            if (row.sources.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    row.sources.forEach { SourceIcon(it, size = 16.dp) }
                }
            }
            if (row.duplicatesHidden > 0) {
                Detail(pluralStringResource(R.plurals.days_duplicates_hidden, row.duplicatesHidden, row.duplicatesHidden))
            }
            row.conflicts.forEach { type ->
                Text(
                    stringResource(R.string.days_contradiction_badge, stringResource(conflictLabel(type))),
                    style = MaterialTheme.typography.labelSmall,
                    color = LifeCacheTheme.colors.conflict,
                    modifier = Modifier
                        .border(Spacing.hairline, LifeCacheTheme.colors.conflict, MaterialTheme.shapes.small)
                        .padding(horizontal = Spacing.s, vertical = 2.dp),
                )
            }
        }
        Text(
            stringResource(R.string.days_confidence, row.confidence),
            style = TimeTextStyle,
            modifier = Modifier.semantics { contentDescription = confidenceDescription },
        )
    }
}

private fun conflictLabel(type: ContradictionType): Int = when (type) {
    ContradictionType.TIMESTAMP_CONFLICT -> R.string.ct_timestamp
    ContradictionType.LOCATION_OUTLIER -> R.string.ct_outlier
    ContradictionType.IMPOSSIBLE_TRAVEL -> R.string.ct_travel
    ContradictionType.PLAN_VS_OBSERVED -> R.string.ct_plan
}

@Composable
private fun DayStrip(days: List<DayCell>, selected: LocalDate?, onSelect: (LocalDate) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(days.size) { if (days.isNotEmpty()) listState.scrollToItem(days.lastIndex) }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        items(days, key = { it.date.toEpochDay() }) { cell -> DayChip(cell, cell.date == selected) { onSelect(cell.date) } }
    }
}

@Composable
private fun DayChip(cell: DayCell, isSelected: Boolean, onClick: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val weekday = cell.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
    val full = cell.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    val description = stringResource(R.string.cd_day_chip, full, cell.count)
    val border = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val fill = if (isSelected) LifeCacheTheme.colors.surfaceHigh else MaterialTheme.colorScheme.surfaceContainer
    Column(
        modifier = Modifier
            .widthIn(min = Spacing.minTouch + Spacing.s)
            .clip(MaterialTheme.shapes.medium)
            .background(fill)
            .border(if (isSelected) 2.dp else Spacing.hairline, border, MaterialTheme.shapes.medium)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                selected = isSelected
            }
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(weekday, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(cell.date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium)
        val dots = if (cell.count == 0) 0 else minOf(MAX_DOTS, 1 + cell.count / SIGNALS_PER_DOT)
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(bottom = 2.dp)) {
            repeat(MAX_DOTS) { i ->
                val color = if (i < dots) LifeCacheTheme.colors.direct else MaterialTheme.colorScheme.outline
                Box(Modifier.size(DotSize).clip(CircleShape).background(color))
            }
        }
    }
}

@Composable
private fun EmptyDay() {
    Column(Modifier.fillMaxWidth().padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        HatchedBox(Modifier.fillMaxWidth().height(72.dp))
        Text(stringResource(R.string.days_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SignalCard(row: SignalRow, zone: ZoneId) {
    val s = row.signal
    val fmt = { ms: Long -> Instant.ofEpochMilli(ms).atZone(zone).format(TimeFormat) }
    LCCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.Top) {
            Thumbnail(s.sourceType, s.provenance, s.uri, s.externalId)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                val time = s.endMs?.let { "${fmt(s.startMs)} - ${fmt(it)}" } ?: fmt(s.startMs)
                Text(time, style = TimeTextStyle, color = MaterialTheme.colorScheme.onSurface)
                Text(s.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                s.text?.takeIf { it.isNotBlank() && it != s.title }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                }
                Detail(stringResource(R.string.days_time_source, stringResource(timeSourceLabel(s.timeSource))))
                s.accuracyM?.let { Detail(stringResource(R.string.days_accuracy, it.toInt())) }
                if (s.sourceType == SourceType.CALENDAR) {
                    Detail(stringResource(R.string.days_planned))
                }
                Meta.read(s.metaJson)["attachment"]?.let { Detail(stringResource(R.string.days_attachment, it)) }
                row.disagreeing.forEach { c ->
                    Text(
                        stringResource(R.string.days_candidate_conflict, stringResource(timeSourceLabel(c.source)), fmt(c.epochMs)),
                        style = MaterialTheme.typography.bodySmall,
                        color = LifeCacheTheme.colors.conflict,
                    )
                }
                row.duplicateOfMs?.let {
                    Text(stringResource(R.string.days_duplicate, fmt(it)), style = MaterialTheme.typography.bodySmall, color = LifeCacheTheme.colors.conflict)
                }
            }
            SourceIcon(s.sourceType)
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Thumbnail(type: SourceType, provenance: Provenance, uri: String?, seed: String) {
    if (type != SourceType.PHOTO && type != SourceType.SCREENSHOT) return
    if (provenance == Provenance.DEMO || uri == null) {
        DemoThumbnail(type, seed, size = ThumbSize)
    } else {
        AsyncImage(
            model = uri,
            contentDescription = stringResource(type.label),
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(ThumbSize).clip(MaterialTheme.shapes.small),
        )
    }
}

fun timeSourceLabel(source: TimestampSource): Int = when (source) {
    TimestampSource.EXIF_OFFSET -> R.string.ts_exif_offset
    TimestampSource.MEDIASTORE_TAKEN -> R.string.ts_mediastore
    TimestampSource.EXIF_NO_OFFSET -> R.string.ts_exif_no_offset
    TimestampSource.FILENAME -> R.string.ts_filename
    TimestampSource.SYSTEM_EVENT -> R.string.ts_system
    TimestampSource.FILE_MTIME -> R.string.ts_file_time
    TimestampSource.CALENDAR_SCHEDULE -> R.string.ts_calendar
    TimestampSource.USER_CONFIRMED -> R.string.ts_user
}
