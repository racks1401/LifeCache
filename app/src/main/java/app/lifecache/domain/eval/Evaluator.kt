package app.lifecache.domain.eval

import app.lifecache.core.time.FixedClock
import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Place
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.pipeline.DraftEvent
import app.lifecache.domain.pipeline.GeoMath
import app.lifecache.domain.pipeline.PipelineInput
import app.lifecache.domain.pipeline.PipelineRunner
import app.lifecache.domain.synthetic.SyntheticConfig
import app.lifecache.domain.synthetic.SyntheticGenerator
import app.lifecache.domain.synthetic.SyntheticWorld
import app.lifecache.domain.util.Meta
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random

enum class Metric(val target: Double, val higherIsBetter: Boolean) {
    EVENT_RECALL(0.85, true),
    EVENT_PRECISION(0.80, true),
    BOUNDARY_ERROR_MIN(3.0, false),
    INFERENCE_PRECISION(0.60, true),
    CALIBRATION_ECE(0.12, false),
    CONTRADICTION_RECALL(0.90, true),
}

data class EvaluationReport(
    val values: Map<Metric, Double>,
    val reliability: List<ReliabilityBin>,
    val seeds: Int,
    val truthEvents: Int,
    val predictions: Int,
    val injected: Int,
) {
    fun passes(m: Metric): Boolean = values.getValue(m).let { if (m.higherIsBetter) it >= m.target else it <= m.target }
}

private data class Injection(val type: ContradictionType, val signalId: Long)

// Runs the real pipeline on noisy synthetic weeks and compares it with the generator's ground truth.
class Evaluator(
    private val config: PipelineConfig = PipelineConfig(),
    private val noise: SyntheticConfig = SyntheticConfig(dropRate = 0.05, timeJitterSec = 45, locationNoiseM = 20.0),
    private val seeds: List<Long> = listOf(11L, 23L, 47L),
) {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 2)
    private val clock = FixedClock(LocalDateTime.of(today, LocalTime.of(23, 59)).atZone(zone).toInstant().toEpochMilli(), zone)

    private class Totals {
        var truthSeen = 0
        var truthFound = 0
        var direct = 0
        var directRight = 0
        var inferred = 0
        var inferredRight = 0
        var injected = 0
        var caught = 0
        var truthAll = 0
        var predictions = 0
        val boundaries = mutableListOf<Pair<Interval, Interval>>()
        val scored = mutableListOf<Scored>()
    }

    fun run(onProgress: (Int, Int) -> Unit = { _, _ -> }): EvaluationReport {
        val t = Totals()
        seeds.forEachIndexed { i, seed ->
            onProgress(i, seeds.size)
            runSeed(seed, t)
        }
        onProgress(seeds.size, seeds.size)
        return EvaluationReport(
            values = mapOf(
                Metric.EVENT_RECALL to Metrics.ratio(t.truthFound, t.truthSeen),
                Metric.EVENT_PRECISION to Metrics.ratio(t.directRight, t.direct),
                Metric.BOUNDARY_ERROR_MIN to Metrics.boundaryErrorMin(t.boundaries),
                Metric.INFERENCE_PRECISION to Metrics.ratio(t.inferredRight, t.inferred),
                Metric.CALIBRATION_ECE to Metrics.expectedCalibrationError(t.scored),
                Metric.CONTRADICTION_RECALL to Metrics.ratio(t.caught, t.injected),
            ),
            reliability = Metrics.reliability(t.scored),
            seeds = seeds.size,
            truthEvents = t.truthAll,
            predictions = t.predictions,
            injected = t.injected,
        )
    }

    private fun runSeed(seed: Long, t: Totals) {
        val world = SyntheticGenerator(seed, clock, zone, noise).generate()
        val places = world.places.mapIndexed { i, p ->
            Place(i + 1L, p.label, p.lat, p.lon, p.radiusM, 0, LabelSource.USER, Provenance.DEMO)
        }
        val (signals, injections) = inject(world, toSignals(world.signals), Random(seed))
        val range = TimeRange.ofDays(world.days.last(), world.days.size, zone)
        val output = PipelineRunner(clock, config, EvalText) { 0L }
            .runForRange(range, PipelineInput(signals, places, emptyMap(), Provenance.DEMO))

        val labelOfKey = output.places.associate { it.key to it.label }
        fun placeOf(e: DraftEvent): String? = e.placeKey?.let(labelOfKey::get) ?: e.startLat
            ?.takeIf { e.kind == EventKind.MOMENT }
            ?.let { lat -> world.places.firstOrNull { GeoMath.distanceM(lat, e.startLon!!, it.lat, it.lon) <= it.radiusM }?.label }
        fun interval(e: DraftEvent) = Interval(e.startMs, e.endMs, placeOf(e))

        val events = output.days.flatMap { it.events }.filter { !it.hidden }
        val direct = events.filter { it.evidenceClass == EvidenceClass.DIRECT }
        val episodes = direct.filter { it.kind == EventKind.EPISODE }
        val inferred = events.filter { it.evidenceClass == EvidenceClass.INFERRED }
        val truth = world.truthEvents.map { Interval(it.startMs, it.endMs, it.placeLabel) to it.hiddenFromSignals }
        val visible = truth.filter { !it.second }.map { it.first }
        val hidden = truth.filter { it.second }.map { it.first }

        t.truthAll += truth.size
        t.truthSeen += visible.size
        t.truthFound += visible.count { v -> direct.any { Metrics.matches(interval(it), v) } }
        t.direct += episodes.size
        episodes.forEach { e ->
            val p = interval(e)
            val hit = truth.map { it.first }.firstOrNull { Metrics.matches(p, it) }
            if (hit != null) {
                t.directRight++
                t.boundaries += p to hit
            }
            t.scored += Scored(e.confidence, hit != null)
        }
        t.inferred += inferred.size
        inferred.forEach { e ->
            val right = hidden.any { Metrics.matches(interval(e), it) }
            if (right) t.inferredRight++
            t.scored += Scored(e.confidence, right)
        }
        t.predictions += episodes.size + inferred.size

        val found = output.days.flatMap { it.contradictions }
        t.injected += injections.size
        t.caught += injections.count { want ->
            found.any { it.type == want.type && (it.signalIdA == want.signalId || it.signalIdB == want.signalId) }
        }
    }

    private fun toSignals(raw: List<RawSignal>) = raw.mapIndexed { i, r ->
        Signal(
            i + 1L, r.sourceType, r.externalId, r.kind, r.startMs, r.endMs, r.zoneId, r.timeSource, r.timeCandidates,
            r.lat, r.lon, r.accuracyM, r.title, r.text, r.uri, r.metaJson, r.provenance, r.contentHash, 0L,
        )
    }

    // Adds faults with known answers: bad fixes, impossible jumps, skewed clocks and plans at the wrong place.
    private fun inject(world: SyntheticWorld, signals: List<Signal>, random: Random): Pair<List<Signal>, List<Injection>> {
        val out = signals.toMutableList()
        val expected = mutableListOf<Injection>()
        var nextId = signals.size + 1L
        val stays = world.truthEvents.filter {
            !it.hiddenFromSignals && it.placeLabel != null && it.endMs - it.startMs >= MIN_STAY_MS
        }.shuffled(random)
        val placeByLabel = world.places.associateBy { it.label }

        fun point(ms: Long, lat: Double, lon: Double, accuracy: Double): Signal {
            val id = nextId++
            return Signal(
                id, SourceType.LOCATION, "inj:$id", SignalKind.OBSERVED, ms, null, zone.id, TimestampSource.SYSTEM_EVENT,
                listOf(TimeCandidate(ms, TimestampSource.SYSTEM_EVENT)), lat, lon, accuracy, "Location point", null, null,
                "{}", Provenance.DEMO, null, 0L,
            )
        }

        stays.take(PER_KIND).forEach { s ->
            val place = placeByLabel.getValue(s.placeLabel!!)
            val p = point((s.startMs + s.endMs) / 2 + ODD_OFFSET_MS, place.lat + FAR_DEG, place.lon, BAD_ACCURACY_M)
            out += p
            expected += Injection(ContradictionType.LOCATION_OUTLIER, p.id)
        }
        stays.drop(PER_KIND).take(PER_KIND).forEach { s ->
            val place = placeByLabel.getValue(s.placeLabel!!)
            val p = point((s.startMs + s.endMs) / 2 + ODD_OFFSET_MS, place.lat + FAR_DEG, place.lon, GOOD_ACCURACY_M)
            out += p
            expected += Injection(ContradictionType.IMPOSSIBLE_TRAVEL, p.id)
        }

        out.filter { s -> s.sourceType == SourceType.PHOTO && s.timeCandidates.any { it.source == TimestampSource.FILENAME } }
            .filter { s -> s.timeCandidates.none { it.source == TimestampSource.EXIF_NO_OFFSET } }
            .shuffled(random).take(PER_KIND).forEach { photo ->
                val skewed = photo.timeCandidates.filter { it.label != "exif" } +
                    TimeCandidate(photo.startMs - SKEW_MS, TimestampSource.EXIF_NO_OFFSET, "exif")
                out[out.indexOfFirst { it.id == photo.id }] = photo.copy(timeCandidates = skewed)
                expected += Injection(ContradictionType.TIMESTAMP_CONFLICT, photo.id)
            }

        val hall = stays.filter { it.placeLabel == SyntheticGenerator.SEMINAR_HALL && it.endMs - it.startMs >= PLAN_MS * 2 }
        hall.take(PER_KIND).forEach { s ->
            val id = nextId++
            val start = s.startMs + PLAN_MS / 2
            out += Signal(
                id, SourceType.CALENDAR, "inj:$id", SignalKind.PLANNED, start, start + PLAN_MS, zone.id,
                TimestampSource.CALENDAR_SCHEDULE, emptyList(), null, null, null, "Injected meeting",
                SyntheticGenerator.LIBRARY, null, Meta.of("location" to SyntheticGenerator.LIBRARY), Provenance.DEMO, null, 0L,
            )
            expected += Injection(ContradictionType.PLAN_VS_OBSERVED, id)
        }
        return out to expected
    }

    private companion object {
        const val PER_KIND = 3
        const val MIN_STAY_MS = 30 * 60_000L
        const val PLAN_MS = 30 * 60_000L
        const val ODD_OFFSET_MS = 90_000L
        const val SKEW_MS = 330 * 60_000L
        const val FAR_DEG = 0.11
        const val BAD_ACCURACY_M = 1_800.0
        const val GOOD_ACCURACY_M = 12.0
    }
}
