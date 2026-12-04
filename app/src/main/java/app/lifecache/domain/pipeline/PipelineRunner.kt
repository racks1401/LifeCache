package app.lifecache.domain.pipeline

import app.lifecache.core.time.Clock
import app.lifecache.domain.model.ContradictionType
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

    fun runForRange(range: TimeRange, input: PipelineInput): PipelineOutput {
        val zone = clock.zone()
        val timings = linkedMapOf<String, Long>()
        fun <T> stage(name: String, block: () -> T): T {
            val t0 = nanoTime()
            return block().also { timings[name] = (nanoTime() - t0) / NANOS_PER_MS }
        }

        val days = daysIn(range)
        val hashes = stage(STAGE_HASH) { days.associateWith { dayHash(it, input) } }
        val changed = days.filter { hashes[it] != input.previousHashes[it.toString()] }
        if (changed.isEmpty()) {
            return PipelineOutput(
                emptyList(), emptyList(),
                PipelineTrace(daysTotal = days.size, daysSkipped = days.size, signalsIn = input.signals.size, stageMs = timings),
            )
        }

        val resolved = stage(STAGE_ALIGN) { input.signals.map(resolver::resolve) }
        val aligned = resolved.map { it.signal }
        val timeConflicts = resolved.mapNotNull { it.conflict }
        val track = stage(STAGE_OUTLIER) { outliers.filter(outliers.buildTrack(aligned)) }
        val movement = stage(STAGE_CLUSTER) { detector.detect(track.kept, aligned.filter(OutlierFilter::isVisit)) }
        // A full rebuild starts automatic places fresh so old clusters cannot pile up.
        val full = changed.size == days.size
        val known = if (full) input.places.filter { it.labelSource == LabelSource.USER } else input.places
        val places = stage(STAGE_PLACES) { PlaceLabeler(config, text, zone).label(movement.stays, known) }
        val contradictions = timeConflicts + track.contradictions
        val built = stage(STAGE_EVENTS) {
            changed.map { d -> d to builder.build(TimeRange.ofDay(d, zone), aligned, movement, places, contradictions) }
        }

        val trace = PipelineTrace(
            daysTotal = days.size,
            daysProcessed = changed.size,
            daysSkipped = days.size - changed.size,
            signalsIn = input.signals.size,
            timesCorrected = input.signals.zip(aligned).count { (a, b) -> a.startMs != b.startMs },
            timestampConflicts = timeConflicts.size,
            trackPoints = track.kept.size + track.dropped.size,
            outliersDropped = track.dropped.size,
            impossibleTravel = track.contradictions.count { it.type == ContradictionType.IMPOSSIBLE_TRAVEL },
            stays = built.sumOf { it.second.stays },
            trips = built.sumOf { it.second.trips },
            moments = built.sumOf { it.second.moments },
            burstsMerged = built.sumOf { it.second.burstsMerged },
            duplicatesHidden = built.sumOf { it.second.duplicatesHidden },
            places = places.places.size,
            events = built.sumOf { it.second.events.size },
            stageMs = timings,
        )
        return PipelineOutput(
            days = built.map { (d, b) -> DayOutput(d.toString(), hashes.getValue(d), b.events, b.contradictions) },
            places = places.places,
            trace = trace,
            replacesAutoPlaces = full,
        )
    }

    private fun daysIn(range: TimeRange): List<LocalDate> {
        val zone = clock.zone()
        val first = Instant.ofEpochMilli(range.startMs).atZone(zone).toLocalDate()
        val last = Instant.ofEpochMilli(range.endMs - 1).atZone(zone).toLocalDate()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
    }

    // Changes in the padded window, user place labels or the config all force a re-run of the day.
    private fun dayHash(day: LocalDate, input: PipelineInput): String {
        val zone = clock.zone()
        val pad = config.dayPaddingDays.toLong()
        val window = TimeRange(
            day.minusDays(pad).atStartOfDay(zone).toInstant().toEpochMilli(),
            day.plusDays(1 + pad).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
        val sb = StringBuilder().append(VERSION).append('|').append(config).append('|').append(zone.id).append('\n')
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
        const val VERSION = 2
        const val STAGE_HASH = "hash"
        const val STAGE_ALIGN = "align"
        const val STAGE_OUTLIER = "outliers"
        const val STAGE_CLUSTER = "cluster"
        const val STAGE_PLACES = "places"
        const val STAGE_EVENTS = "events"
        private const val NANOS_PER_MS = 1_000_000L
    }
}
