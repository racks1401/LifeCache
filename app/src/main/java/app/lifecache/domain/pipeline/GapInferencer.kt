package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.TimeRange
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.floor
import kotlin.math.roundToInt

@Serializable
data class InferenceExplanation(val rule: InferenceRule, val steps: List<String>, val confirm: String) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun decode(s: String): InferenceExplanation? = runCatching { json.decodeFromString(serializer(), s) }.getOrNull()
    }
}

class GapInferencer(
    private val config: PipelineConfig,
    private val text: EventText,
    private val zone: ZoneId,
) {
    private val detector = ContradictionDetector(config, text)
    private val gapMinMs = config.gapMinForInferenceMin * MS_PER_MIN

    private data class Gap(val start: Long, val end: Long, val prev: DraftEvent, val next: DraftEvent) {
        val minutes: Int get() = ((end - start) / MS_PER_MIN).toInt()
    }

    // direct holds the visible DIRECT events of the day and its neighbours, so edge gaps have both sides.
    fun infer(
        day: TimeRange,
        direct: List<DraftEvent>,
        signals: List<Signal>,
        trackTimes: List<Long>,
        places: List<PlaceDraft>,
        contradictions: List<DraftContradiction>,
        feedback: FeedbackState,
    ): List<DraftEvent> {
        val r1 = planned(day, direct, signals, places, contradictions, feedback)
        val tops = direct.filter { it.isTopLevel && it.evidenceClass == EvidenceClass.DIRECT && !it.hidden }
            .sortedWith(compareBy({ it.startMs }, { it.endMs }))
        val gaps = gaps(tops).filter { it.start < day.endMs && it.end > day.startMs }
        val fromGaps = gaps.mapNotNull { gap -> rule(gap, trackTimes, places, feedback, day) }
        return (r1 + fromGaps).map(feedback::apply)
    }

    private fun planned(
        day: TimeRange,
        direct: List<DraftEvent>,
        signals: List<Signal>,
        places: List<PlaceDraft>,
        contradictions: List<DraftContradiction>,
        feedback: FeedbackState,
    ): List<DraftEvent> = ContradictionDetector.calendarIn(day, signals).mapNotNull { plan ->
        val end = plan.endMs!!
        val window = end - plan.startMs
        if (window <= 0) return@mapNotNull null
        val conflict = contradictions.firstOrNull { it.type == ContradictionType.PLAN_VS_OBSERVED && it.signalIdA == plan.id }
        if (conflict != null && conflict.resolution in BLOCKING) return@mapNotNull null
        if (direct.any { !it.hidden && it.label.equals(plan.title, ignoreCase = true) }) return@mapNotNull null
        val planned = detector.plannedPlace(plan, places)
        val stays = direct.filter { it.isStay && !it.hidden && ContradictionDetector.overlap(it.startMs, it.endMs, plan.startMs, end) > 0 }
        val location = ContradictionDetector.location(plan)
        val fitting = when {
            conflict != null || location == null -> stays
            planned != null -> stays.filter { it.placeKey == planned.key }
            // An unknown venue can be an unnamed or numbered place, never Home, Campus or a place the user named.
            else -> stays.filter { s -> s.placeKey == null || places.firstOrNull { it.key == s.placeKey }?.let(::isAnonymous) != false }
        }
        val overlapMs = fitting.sumOf { ContradictionDetector.overlap(it.startMs, it.endMs, plan.startMs, end) }
        val fraction = (overlapMs.toDouble() / window).coerceAtMost(1.0)
        val moments = direct.filter { it.kind == EventKind.MOMENT && !it.hidden && it.startMs >= plan.startMs && it.startMs < end }
        if (fraction <= 0.0 && moments.isEmpty()) return@mapNotNull null
        val placeMatch = planned != null && fitting.any { it.placeKey == planned.key }
        val raw = config.r1Base + config.r1OverlapWeight * fraction + if (placeMatch) config.r1PlaceMatchBonus else 0.0
        val parent = fitting.maxByOrNull { ContradictionDetector.overlap(it.startMs, it.endMs, plan.startMs, end) }
        val observed = parent?.placeKey?.let { k -> places.firstOrNull { it.key == k }?.label }
        val steps = text.r1Saw(
            plan.title, planned?.label ?: ContradictionDetector.location(plan), observed,
            (fraction * PERCENT).roundToInt(), moments.take(MAX_EVIDENCE).map { it.label },
        )
        inferred(
            InferenceRule.R1_PLANNED_AND_PRESENT, plan.startMs, end, day, raw, feedback, EventKind.MOMENT,
            text.likelyActivity(plan.title), steps, parent?.key, parent?.placeKey,
            (fitting + moments).map { it.key }, listOf(plan.id), parent,
        )
    }

    private fun gaps(tops: List<DraftEvent>): List<Gap> {
        val out = mutableListOf<Gap>()
        var reach: DraftEvent? = null
        for (e in tops) {
            val prev = reach
            if (prev != null && e.startMs - prev.endMs >= gapMinMs) out += Gap(prev.endMs, e.startMs, prev, e)
            if (prev == null || e.endMs >= prev.endMs) reach = e
        }
        return out
    }

    private fun rule(gap: Gap, trackTimes: List<Long>, places: List<PlaceDraft>, feedback: FeedbackState, day: TimeRange): DraftEvent? {
        val aLat = gap.prev.endLat ?: return null
        val aLon = gap.prev.endLon ?: return null
        val bLat = gap.next.startLat ?: return null
        val bLon = gap.next.startLon ?: return null
        val dist = GeoMath.distanceM(aLat, aLon, bLat, bLon)
        val pointsInside = trackTimes.any { it > gap.start && it < gap.end }
        val from = placeOf(gap.prev, aLat, aLon, places)
        val to = placeOf(gap.next, bLat, bLon, places)
        val basis = listOf(gap.prev.key, gap.next.key)

        // A whole day with nothing recorded is not filled in, even between two stays at one place.
        if (!pointsInside && dist < config.stayRadiusM && gap.minutes <= config.r2MaxGapMin) {
            val place = from ?: to
            val steps = floor(gap.minutes.toDouble() / config.r2StepMin)
            val raw = maxOf(config.r2Floor, config.r2Base - config.r2StepPer30Min * steps)
            val name = place?.label ?: text.unnamedPlace()
            return inferred(
                InferenceRule.R2_CONTINUITY_STAY, gap.start, gap.end, day, raw, feedback, EventKind.EPISODE,
                text.likelyStayed(name), text.r2Saw(name, gap.minutes), null, place?.key, basis, emptyList(), gap.prev,
                aLat, aLon, bLat, bLon,
            )
        }
        if (dist >= config.r3MinDistanceM) {
            val implied = GeoMath.speedKmh(dist, gap.end - gap.start)
            val mode = when {
                implied < config.walkMaxKmh -> TravelMode.WALK
                implied < config.cycleMaxKmh -> TravelMode.CYCLE
                else -> TravelMode.VEHICLE
            }
            val speed = when (mode) {
                TravelMode.WALK -> config.walkSpeedKmh
                TravelMode.CYCLE -> config.cycleSpeedKmh
                TravelMode.VEHICLE -> config.vehicleSpeedKmh
            }
            val expectedMin = dist / M_PER_KM / speed * MIN_PER_HOUR
            if (gap.minutes <= 2 * expectedMin + config.r3SlackMin) {
                val minutes = expectedMin.roundToInt().coerceAtLeast(1)
                return inferred(
                    InferenceRule.R3_TRANSIT, gap.start, gap.end, day, config.r3Confidence, feedback, EventKind.EPISODE,
                    text.likelyTravel(mode, to?.label, minutes),
                    text.r3Saw(from?.label, to?.label, dist.roundToInt(), gap.minutes, mode, minutes),
                    null, null, basis, emptyList(), gap.prev, aLat, aLon, bLat, bLon,
                )
            }
            return null
        }
        if (from != null && to != null && isHome(from) && isHome(to) && gap.minutes <= config.r4MaxGapMin && spansNight(gap)) {
            return inferred(
                InferenceRule.R4_NIGHT_AT_HOME, gap.start, gap.end, day, config.r4Confidence, feedback, EventKind.EPISODE,
                text.likelyHomeOvernight(), text.r4Saw(clock(gap.start), clock(gap.end)), null, from.key, basis, emptyList(),
                gap.prev, aLat, aLon, bLat, bLon,
            )
        }
        return null
    }

    private fun inferred(
        rule: InferenceRule,
        start: Long,
        end: Long,
        day: TimeRange,
        raw: Double,
        feedback: FeedbackState,
        kind: EventKind,
        label: String,
        steps: List<String>,
        parentKey: String?,
        placeKey: Int?,
        basis: List<String>,
        basisSignals: List<Long>,
        neighbour: DraftEvent?,
        aLat: Double? = neighbour?.endLat,
        aLon: Double? = neighbour?.endLon,
        bLat: Double? = aLat,
        bLon: Double? = aLon,
    ): DraftEvent? {
        val s = maxOf(start, day.startMs)
        val e = minOf(end, day.endMs)
        if (e <= s) return null
        val trust = feedback.trust(rule)
        val confidence = minOf(raw * trust, config.inferredConfidenceCap)
        val breakdown = ScoreBreakdown(
            signals = emptyList(), base = raw, corroborationBonus = 0.0, penaltyFactor = 1.0, confidence = confidence,
            rule = rule, ruleTrust = trust, cap = config.inferredConfidenceCap,
        )
        return DraftEvent(
            key = "${DraftEvent.INFERRED_PREFIX}${rule.name}:${start / MS_PER_MIN}:${end / MS_PER_MIN}",
            kind = kind, parentKey = parentKey, startMs = s, endMs = e, placeKey = placeKey, label = label,
            evidenceClass = EvidenceClass.INFERRED, confidence = confidence,
            explanation = InferenceExplanation(rule, steps, text.confirmHint(rule)).encode(),
            breakdownJson = ConfidenceScorer.encode(breakdown), signalIds = basisSignals, sourceTypes = emptySet(),
            ruleId = rule, derivedFromKeys = basis.distinct(), derivedFromSignals = basisSignals,
            startLat = aLat, startLon = aLon, endLat = bLat, endLon = bLon,
        )
    }

    private fun placeOf(e: DraftEvent, lat: Double, lon: Double, places: List<PlaceDraft>): PlaceDraft? =
        e.placeKey?.let { k -> places.firstOrNull { it.key == k } }
            ?: places.filter { GeoMath.distanceM(lat, lon, it.centerLat, it.centerLon) <= maxOf(config.placeClusterRadiusM, it.radiusM) }
                .minByOrNull { GeoMath.distanceM(lat, lon, it.centerLat, it.centerLon) }

    private fun isHome(p: PlaceDraft) = p.label.equals(text.placeHome(), ignoreCase = true)

    private fun isAnonymous(p: PlaceDraft) = p.labelSource == LabelSource.AUTO &&
        !p.label.equals(text.placeHome(), ignoreCase = true) && !p.label.equals(text.placeCampus(), ignoreCase = true)

    private fun spansNight(gap: Gap): Boolean {
        val first = Instant.ofEpochMilli(gap.start).atZone(zone).toLocalDate().minusDays(1)
        val last = Instant.ofEpochMilli(gap.end).atZone(zone).toLocalDate()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.any { d ->
            val nightStart = d.atTime(config.nightStartHour, 0).atZone(zone).toInstant().toEpochMilli()
            val nightEnd = d.plusDays(1).atTime(config.nightEndHour, 0).atZone(zone).toInstant().toEpochMilli()
            gap.start <= nightStart && gap.end >= nightEnd
        }
    }

    private fun clock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(HHMM)

    companion object {
        private const val MS_PER_MIN = 60_000L
        private const val M_PER_KM = 1000.0
        private const val MIN_PER_HOUR = 60.0
        private const val PERCENT = 100
        private const val MAX_EVIDENCE = 3
        private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val BLOCKING = setOf(Resolution.PENDING, Resolution.USER_TRUSTED_B)
    }
}
