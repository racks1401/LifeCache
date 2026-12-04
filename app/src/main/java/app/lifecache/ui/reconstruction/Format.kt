package app.lifecache.ui.reconstruction

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.lifecache.R
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.query.DayPart
import app.lifecache.domain.query.ParsedQuery
import app.lifecache.domain.query.ReconstructionResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val Hm: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun clock(ms: Long, zone: ZoneId): String = Instant.ofEpochMilli(ms).atZone(zone).format(Hm)

@Composable
fun partLabel(part: DayPart): String = stringResource(
    when (part) {
        DayPart.MORNING -> R.string.part_morning
        DayPart.AFTERNOON -> R.string.part_afternoon
        DayPart.EVENING -> R.string.part_evening
        DayPart.NIGHT -> R.string.part_night
    },
)

@Composable
fun interpretation(q: ParsedQuery): String {
    val locale = LocalConfiguration.current.locales[0]
    val date = DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale)
    val s = q.span
    val base = when {
        s.from != s.to -> stringResource(R.string.span_days, s.from.format(date), s.to.format(date))
        s.fromTime != null -> stringResource(R.string.span_hours, s.from.format(date), s.fromTime!!.format(Hm), s.toTime!!.format(Hm))
        s.part != null -> stringResource(R.string.span_part, s.from.format(date), partLabel(s.part!!))
        else -> stringResource(R.string.span_day, s.from.format(date))
    }
    return if (q.keywords.isEmpty()) base else stringResource(R.string.span_focus, base, q.keywords.joinToString(" "))
}

@Composable
fun longDate(q: ParsedQuery): String =
    q.span.from.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))

@Composable
fun summaryHeadline(r: ReconstructionResult): String {
    val moments = pluralStringResource(R.plurals.summary_counts_moments, r.counts.moments, r.counts.moments)
    val base = stringResource(R.string.summary_counts, moments, r.counts.direct, r.counts.inferred)
    return if (r.counts.conflicts == 0) base
    else base + stringResource(R.string.list_separator) + pluralStringResource(R.plurals.summary_counts_conflicts, r.counts.conflicts, r.counts.conflicts)
}

@Composable
fun summarySentence(r: ReconstructionResult, zone: ZoneId): String {
    if (r.isEmpty) return stringResource(R.string.summary_empty)
    val parts = mutableListOf<String>()
    val first = r.firstMs
    val last = r.lastMs
    if (r.counts.moments > 0 && first != null && last != null) {
        parts += pluralStringResource(R.plurals.summary_moments_between, r.counts.moments, r.counts.moments, clock(first, zone), clock(last, zone))
        parts += stringResource(R.string.summary_backing, r.counts.direct, r.counts.inferred)
    } else {
        parts += stringResource(R.string.summary_no_moments)
    }
    if (r.counts.conflicts > 0) parts += pluralStringResource(R.plurals.summary_conflicts_open, r.counts.conflicts, r.counts.conflicts)
    return parts.joinToString(" ")
}

@Composable
fun ruleName(rule: InferenceRule): String = stringResource(
    when (rule) {
        InferenceRule.R1_PLANNED_AND_PRESENT -> R.string.rule_r1
        InferenceRule.R2_CONTINUITY_STAY -> R.string.rule_r2
        InferenceRule.R3_TRANSIT -> R.string.rule_r3
        InferenceRule.R4_NIGHT_AT_HOME -> R.string.rule_r4
    },
)

@Composable
fun resolutionLabel(r: Resolution): String = stringResource(
    when (r) {
        Resolution.AUTO -> R.string.resolution_auto
        Resolution.PENDING -> R.string.resolution_pending
        Resolution.USER_TRUSTED_A -> R.string.resolution_trusted_a
        Resolution.USER_TRUSTED_B -> R.string.resolution_trusted_b
        Resolution.USER_KEEP_BOTH -> R.string.resolution_keep_both
    },
)
