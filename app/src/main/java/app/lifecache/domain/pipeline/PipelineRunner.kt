package app.lifecache.domain.pipeline

import app.lifecache.core.time.Clock
import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.util.ContentHash
import java.time.Instant
import java.time.LocalDate

class PipelineRunner(
    private val clock: Clock,
    private val config: PipelineConfig,
    private val text: EventText,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private val resolver = TimestampResolver(config, text)
    private val outliers = OutlierFilter(config, text)
    private val detector = StayPointDetector(config)
    private val scorer = ConfidenceScorer(config)
    private val builder = EventBuilder(config, text, scorer)
    private val contradictions = ContradictionDetector(config, text)
    private val inferencer = GapInferencer(config, text, clock.zone())

    fun runForRange(range: TimeRange, input: PipelineInput, onStage: (String) -> Unit = {}): PipelineOutput {
        val zone = clock.zone()
        val timings = linkedMapOf<String, Long>()
        fun <T> stage(name: String, block: () -> T): T {
            val t0 = nanoTime()
            return block().also { timings[name] = (nanoTime() - t0) / NANOS_PER_MS }
        }
        val feedback = FeedbackState(input.feedback, config)

        val days = daysIn(range)
        val hashes = stage(STAGE_HASH) { days.associateWith { dayHash(it, input, feedback) } }
        val changed = days.filter { hashes[it] != input.previousHashes[it.toString()] }
        if (changed.isEmpty()) {
            PROGRESS.forEach(onStage)
            return PipelineOutput(
                emptyList(), emptyList(),
                PipelineTrace(daysTotal = days.size, daysSkipped = days.size, signalsIn = input.signals.size, stageMs = timings),
            )
        }

        val resolved = stage(STAGE_ALIGN) { input.signals.map(resolver::resolve) }
        val aligned = resolved.map { it.signal }
        val timeConflicts = resolved.mapNotNull { it.conflict }
        onStage(STAGE_ALIGN)

        val distrusted = distrustedPoints(feedback)
        val track = stage(STAGE_OUTLIER) { outliers.filter(outliers.buildTrack(aligned).filter { it.signal.id !in distrusted.keys }) }
        val movement = stage(STAGE_CLUSTER) { detector.detect(track.kept, aligned.filter(OutlierFilter::isVisit)) }
        // A full rebuild starts automatic places fresh so old clusters cannot pile up.
        val full = changed.size == days.size
        val known = if (full) input.places.filter { it.labelSource == LabelSource.USER } else input.places
        val places = stage(STAGE_PLACES) { PlaceLabeler(config, text, zone).label(movement.stays, known) }
        onStage(STAGE_CLUSTER)

        val byId = aligned.associateBy { it.id }
        val kept = distrusted.values.mapNotNull { key -> restore(key, byId) }
        val base = (timeConflicts + track.contradictions + kept).map(feedback::apply)
        val baseKeys = base.map { it.key }.toSet()
        val neighbours = mutableMapOf<LocalDate, List<DraftEvent>>()
        fun directFor(d: LocalDate) = neighbours.getOrPut(d) {
            builder.build(TimeRange.ofDay(d, zone), aligned, movement, places, base).events.map(feedback::apply)
        }
        val scored = stage(STAGE_SCORE) {
            changed.associateWith { d ->
                val day = TimeRange.ofDay(d, zone)
                val first = builder.build(day, aligned, movement, places, base)
                val extra = (
                    contradictions.planVsObserved(day, first.events, aligned, places.places) +
                        contradictions.impossibleStays(first.events, baseKeys)
                    ).map(feedback::apply)
                if (extra.isEmpty()) first else builder.build(day, aligned, movement, places, base + extra)
            }
        }
        onStage(STAGE_SCORE)

        val trackTimes = track.kept.map { it.timeMs }
        val output = stage(STAGE_INFER) {
            changed.map { d ->
                val day = TimeRange.ofDay(d, zone)
                val b = scored.getValue(d)
                val direct = b.events.map(feedback::apply)
                val around = (directFor(d.minusDays(1)) + direct + directFor(d.plusDays(1)))
                    .filter { it.evidenceClass == EvidenceClass.DIRECT && !it.hidden }
                val inferred = inferencer.infer(day, around, aligned, trackTimes, places.places, b.contradictions, feedback)
                val events = (direct + inferred).sortedWith(compareBy({ it.startMs }, { it.kind }, { it.key }))
                DayOutput(d.toString(), hashes.getValue(d), events, b.contradictions, GraphBuilder.build(events, b.contradictions))
            }
        }
        onStage(STAGE_INFER)

        val trace = PipelineTrace(
            daysTotal = days.size,
            daysProcessed = changed.size,
            daysSkipped = days.size - changed.size,
            signalsIn = input.signals.size,
            timesCorrected = input.signals.zip(aligned).count { (a, b) -> a.startMs != b.startMs },
            timestampConflicts = timeConflicts.size,
            trackPoints = track.kept.size + track.dropped.size,
            outliersDropped = track.dropped.size,
            impossibleTravel = output.sumOf { o -> o.contradictions.count { it.type == ContradictionType.IMPOSSIBLE_TRAVEL } },
            stays = scored.values.sumOf { it.stays },
            trips = scored.values.sumOf { it.trips },
            moments = scored.values.sumOf { it.moments },
            burstsMerged = scored.values.sumOf { it.burstsMerged },
            duplicatesHidden = scored.values.sumOf { it.duplicatesHidden },
            places = places.places.size,
            events = output.sumOf { it.events.size },
            inferred = output.sumOf { o -> o.events.count { it.ruleId != null && it.evidenceClass == EvidenceClass.INFERRED } },
            contradictions = output.sumOf { it.contradictions.size },
            edges = output.sumOf { it.edges.size },
            stageMs = timings,
        )
        return PipelineOutput(days = output, places = places.places, trace = trace, replacesAutoPlaces = full)
    }

    // Trusting one side of an impossible jump drops the other point from the track.
    private fun distrustedPoints(feedback: FeedbackState): Map<Long, String> {
        val prefix = "c:${ContradictionType.IMPOSSIBLE_TRAVEL.name}:"
        fun parse(key: String) = key.removePrefix(prefix).split(':').let { it[0].toLongOrNull() to it.getOrNull(1)?.toLongOrNull() }
        val out = mutableMapOf<Long, String>()
        feedback.trustedA().filter { it.startsWith(prefix) }.forEach { k -> parse(k).second?.let { out[it] = k } }
        feedback.trustedB().filter { it.startsWith(prefix) }.forEach { k -> parse(k).first?.let { out[it] = k } }
        return out
    }

    private fun restore(key: String, byId: Map<Long, Signal>): DraftContradiction? {
        val parts = key.split(':')
        val a = byId[parts.getOrNull(2)?.toLongOrNull()] ?: return null
        val b = byId[parts.getOrNull(3)?.toLongOrNull()] ?: return null
        if (a.lat == null || a.lon == null || b.lat == null || b.lon == null) return null
        val dist = GeoMath.distanceM(a.lat, a.lon, b.lat, b.lon)
        val dt = b.startMs - a.startMs
        val speed = GeoMath.speedKmh(dist, dt)
        return DraftContradiction(
            ContradictionType.IMPOSSIBLE_TRAVEL, a.id, b.id,
            (speed / config.maxSpeedKmh / 2).coerceIn(config.impossibleTravelMinSeverity, 1.0), Resolution.PENDING,
            text.impossibleTravel(dist.toInt(), (dt / MS_PER_MIN).toInt(), if (speed.isInfinite()) Int.MAX_VALUE else speed.toInt()),
            "{}", b.startMs,
        )
    }

    private fun daysIn(range: TimeRange): List<LocalDate> {
        val zone = clock.zone()
        val first = Instant.ofEpochMilli(range.startMs).atZone(zone).toLocalDate()
        val last = Instant.ofEpochMilli(range.endMs - 1).atZone(zone).toLocalDate()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
    }

    // Changes in the padded window, user place labels or the config all force a re-run of the day.
    private fun dayHash(day: LocalDate, input: PipelineInput, feedback: FeedbackState): String {
        val zone = clock.zone()
        val pad = config.dayPaddingDays.toLong()
        val window = TimeRange(
            day.minusDays(pad).atStartOfDay(zone).toInstant().toEpochMilli(),
            day.plusDays(1 + pad).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
        val sb = StringBuilder().append(VERSION).append('|').append(config).append('|').append(zone.id).append('\n')
            .append(feedback.fingerprint()).append('\n')
        input.places.filter { it.labelSource == LabelSource.USER }.sortedBy { it.id }
            .forEach { sb.append(it.id).append(it.label).append(it.centerLat).append(it.centerLon).append('\n') }
        input.signals.filter { it.startMs in window || (it.endMs != null && it.startMs < window.endMs && it.endMs > window.startMs) }
            .sortedBy { it.id }.forEach { sb.append(fingerprint(it)).append('\n') }
        return ContentHash.ofText(sb.toString())
    }

    private fun fingerprint(s: Signal) = listOf(
        s.id, s.sourceType, s.kind, s.startMs, s.endMs, s.timeSource, s.timeCandidates, s.lat, s.lon,
        s.accuracyM, s.title, s.text, s.metaJson, s.contentHash,
    ).joinToString("|")

    companion object {
        const val VERSION = 3
        const val STAGE_HASH = "hash"
        const val STAGE_ALIGN = "align"
        const val STAGE_OUTLIER = "outliers"
        const val STAGE_CLUSTER = "cluster"
        const val STAGE_PLACES = "places"
        const val STAGE_SCORE = "score"
        const val STAGE_INFER = "infer"
        val PROGRESS = listOf(STAGE_ALIGN, STAGE_CLUSTER, STAGE_SCORE, STAGE_INFER)
        private const val MS_PER_MIN = 60_000L
        private const val NANOS_PER_MS = 1_000_000L
    }
}
