package app.lifecache.domain.query

import app.lifecache.domain.model.Contradiction
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.pipeline.ConfidenceScorer

sealed interface TimelineItem {
    val startMs: Long
    val endMs: Long

    data class Entry(
        val event: Event,
        val sources: List<SourceType>,
        val conflicts: List<Contradiction>,
        val children: List<Entry> = emptyList(),
        val duplicatesHidden: Int = 0,
    ) : TimelineItem {
        override val startMs get() = event.startMs
        override val endMs get() = event.endMs
    }

    data class NoEvidence(override val startMs: Long, override val endMs: Long) : TimelineItem
}

data class Coverage(val directMin: Int, val inferredMin: Int, val unknownMin: Int, val segments: List<CoverageSegment>)

enum class CoverageKind { DIRECT, INFERRED, UNKNOWN }

data class CoverageSegment(val startMs: Long, val endMs: Long, val kind: CoverageKind)

data class ResultCounts(val moments: Int, val direct: Int, val inferred: Int, val conflicts: Int, val duplicatesHidden: Int)

data class ReconstructionResult(
    val query: ParsedQuery,
    val range: TimeRange,
    val items: List<TimelineItem>,
    val coverage: Coverage,
    val overallConfidence: Double?,
    val counts: ResultCounts,
    val firstMs: Long?,
    val lastMs: Long?,
    val focusEventId: Long?,
    val contradictions: List<Contradiction>,
) {
    val isEmpty: Boolean get() = items.none { it is TimelineItem.Entry }
}

data class ReconstructionInput(
    val query: ParsedQuery,
    val events: List<Event>,
    val sources: Map<Long, List<SourceType>>,
    val contradictions: List<Contradiction>,
    // Search hits per event id, from full-text search over signals and labels.
    val matches: Map<Long, Double>,
    val nowMs: Long,
)

class QueryEngine(private val config: PipelineConfig) {
    private val unknownMinMs = config.unknownGapMinMin * MS_PER_MIN

    fun reconstruct(input: ReconstructionInput): ReconstructionResult {
        val range = input.query.range
        val end = minOf(range.endMs, maxOf(range.startMs, input.nowMs))
        val visible = input.events.filter { e ->
            !e.hidden && e.startMs < range.endMs && (e.endMs > range.startMs || e.startMs >= range.startMs)
        }
            .distinctBy { it.id }
        val conflictsBy = input.contradictions.filter { it.eventId != null }.groupBy { it.eventId!! }
        fun entry(e: Event, children: List<TimelineItem.Entry> = emptyList()) = TimelineItem.Entry(
            e, input.sources[e.id].orEmpty(), conflictsBy[e.id].orEmpty(), children,
            ConfidenceScorer.decode(e.breakdownJson)?.hiddenDuplicates ?: 0,
        )
        val ids = visible.map { it.id }.toSet()
        val childrenOf = visible.filter { it.parentId != null && it.parentId in ids }.groupBy { it.parentId!! }
        val tops = visible.filter { it.parentId == null || it.parentId !in ids }.sortedWith(ORDER)
            .map { e -> entry(e, childrenOf[e.id].orEmpty().sortedWith(ORDER).map { entry(it) }) }

        val segments = coverage(tops.map { it.event } + childrenOf.values.flatten(), range.startMs, end)
        val gaps = segments.filter { it.kind == CoverageKind.UNKNOWN && it.endMs - it.startMs >= unknownMinMs }
            .map { TimelineItem.NoEvidence(it.startMs, it.endMs) }
        val items = (tops + gaps).sortedWith(compareBy<TimelineItem>({ it.startMs }, { if (it is TimelineItem.NoEvidence) 1 else 0 }))

        val all = tops.flatMap { listOf(it) + it.children }
        // Inferred episodes count as items too, so direct plus inferred adds up to the total.
        val moments = all.filter { it.event.kind == EventKind.MOMENT || it.event.evidenceClass == EvidenceClass.INFERRED }
        val relevant = input.contradictions.filter { c -> c.eventId == null || c.eventId in ids }
        return ReconstructionResult(
            query = input.query,
            range = range,
            items = items,
            coverage = Coverage(
                minutes(segments, CoverageKind.DIRECT), minutes(segments, CoverageKind.INFERRED),
                minutes(segments, CoverageKind.UNKNOWN), segments,
            ),
            overallConfidence = overall(tops.map { it.event }, range.startMs, end),
            counts = ResultCounts(
                moments = moments.size,
                direct = moments.count { it.event.evidenceClass == EvidenceClass.DIRECT },
                inferred = moments.count { it.event.evidenceClass == EvidenceClass.INFERRED },
                conflicts = relevant.count { it.resolution == Resolution.PENDING },
                duplicatesHidden = all.sumOf { it.duplicatesHidden },
            ),
            firstMs = moments.minOfOrNull { it.event.startMs },
            lastMs = moments.maxOfOrNull { it.event.endMs },
            focusEventId = focus(tops, input.matches),
            contradictions = relevant,
        )
    }

    // The focus is the top-level episode holding the best keyword match; matching ranks, it never filters.
    private fun focus(tops: List<TimelineItem.Entry>, matches: Map<Long, Double>): Long? {
        if (matches.isEmpty()) return null
        return tops.map { t -> t to (matches[t.event.id] ?: 0.0) + t.children.sumOf { matches[it.event.id] ?: 0.0 } }
            .filter { it.second > 0 }
            .maxWithOrNull(compareBy<Pair<TimelineItem.Entry, Double>> { it.second }.thenBy { if (it.first.event.kind == EventKind.EPISODE) 1 else 0 })
            ?.first?.event?.id
    }

    private fun coverage(events: List<Event>, start: Long, end: Long): List<CoverageSegment> {
        if (end <= start) return emptyList()
        fun spans(cls: EvidenceClass) = events.filter { it.evidenceClass == cls }
            .map { maxOf(it.startMs, start) to minOf(maxOf(it.endMs, it.startMs + MS_PER_MIN), end) }
            .filter { it.second > it.first }
        val direct = merge(spans(EvidenceClass.DIRECT))
        val inferred = subtract(merge(spans(EvidenceClass.INFERRED)), direct)
        val known = merge(direct + inferred)
        val unknown = subtract(listOf(start to end), known)
        return (
            direct.map { CoverageSegment(it.first, it.second, CoverageKind.DIRECT) } +
                inferred.map { CoverageSegment(it.first, it.second, CoverageKind.INFERRED) } +
                unknown.map { CoverageSegment(it.first, it.second, CoverageKind.UNKNOWN) }
            ).sortedBy { it.startMs }
    }

    private fun overall(tops: List<Event>, start: Long, end: Long): Double? {
        val weighted = tops.map { e ->
            val w = (minOf(e.endMs, end) - maxOf(e.startMs, start)).coerceAtLeast(MS_PER_MIN)
            e.confidence to w.toDouble()
        }
        val total = weighted.sumOf { it.second }
        return if (total <= 0) null else weighted.sumOf { it.first * it.second } / total
    }

    private fun minutes(s: List<CoverageSegment>, kind: CoverageKind) =
        (s.filter { it.kind == kind }.sumOf { it.endMs - it.startMs } / MS_PER_MIN).toInt()

    companion object {
        private const val MS_PER_MIN = 60_000L
        private val ORDER = compareBy<Event>({ it.startMs }, { it.kind }, { it.id })

        fun merge(spans: List<Pair<Long, Long>>): List<Pair<Long, Long>> = spans.sortedBy { it.first }.fold(mutableListOf()) { acc, s ->
            val last = acc.lastOrNull()
            if (last != null && s.first <= last.second) acc[acc.lastIndex] = last.first to maxOf(last.second, s.second) else acc += s
            acc
        }

        fun subtract(from: List<Pair<Long, Long>>, cut: List<Pair<Long, Long>>): List<Pair<Long, Long>> = from.flatMap { (a, b) ->
            var pieces = listOf(a to b)
            for ((c, d) in cut) {
                pieces = pieces.flatMap { (x, y) ->
                    if (d <= x || c >= y) listOf(x to y) else listOfNotNull((x to c).takeIf { c > x }, (d to y).takeIf { y > d })
                }
            }
            pieces
        }
    }
}
