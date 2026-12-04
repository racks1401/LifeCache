package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.util.Meta
import kotlin.math.roundToInt

class ContradictionDetector(private val config: PipelineConfig, private val text: EventText) {

    fun planVsObserved(day: TimeRange, events: List<DraftEvent>, signals: List<Signal>, places: List<PlaceDraft>): List<DraftContradiction> {
        val labels = places.associate { it.key to it.label }
        return calendarIn(day, signals).mapNotNull { plan ->
            val planned = plannedPlace(plan, places) ?: return@mapNotNull null
            val window = plan.endMs!! - plan.startMs
            if (window <= 0) return@mapNotNull null
            val elsewhere = events.filter { it.isStay && it.placeKey != planned.key }
                .map { it to overlap(it.startMs, it.endMs, plan.startMs, plan.endMs!!) }
                .filter { it.second > 0 }
            val total = elsewhere.sumOf { it.second }
            if (total < window * config.planMismatchMinFraction) return@mapNotNull null
            val main = elsewhere.maxBy { it.second }.first
            val observed = main.placeKey?.let(labels::get) ?: text.unnamedPlace()
            val percent = (100.0 * total / window).roundToInt()
            DraftContradiction(
                ContradictionType.PLAN_VS_OBSERVED, plan.id, main.signalIds.firstOrNull(), config.planVsObservedSeverity,
                Resolution.PENDING, text.planVsObserved(plan.title, planned.label, observed, percent),
                Meta.of("plannedPlace" to planned.label, "observedPlace" to observed, "percent" to percent, "observedEvent" to main.key),
                plan.startMs, main.key,
            )
        }
    }

    // Two stays at different places closer in time than travel allows.
    fun impossibleStays(events: List<DraftEvent>, known: Set<String>): List<DraftContradiction> =
        events.filter { it.isStay && it.startLat != null }.sortedBy { it.startMs }.zipWithNext().mapNotNull { (a, b) ->
            if (a.placeKey != null && a.placeKey == b.placeKey) return@mapNotNull null
            val dist = GeoMath.distanceM(a.endLat!!, a.endLon!!, b.startLat!!, b.startLon!!)
            if (dist <= 2 * config.stayRadiusM) return@mapNotNull null
            val dt = b.startMs - a.endMs
            val speed = GeoMath.speedKmh(dist, dt)
            if (speed <= config.maxSpeedKmh) return@mapNotNull null
            val idA = a.signalIds.lastOrNull() ?: return@mapNotNull null
            val idB = b.signalIds.firstOrNull() ?: return@mapNotNull null
            val c = DraftContradiction(
                ContradictionType.IMPOSSIBLE_TRAVEL, idA, idB,
                (speed / config.maxSpeedKmh / 2).coerceIn(config.impossibleTravelMinSeverity, 1.0), Resolution.PENDING,
                text.impossibleTravel(dist.roundToInt(), (dt / MS_PER_MIN).toInt(), if (speed.isInfinite()) Int.MAX_VALUE else speed.roundToInt()),
                Meta.of("distanceM" to dist.roundToInt(), "fromEvent" to a.key, "toEvent" to b.key), b.startMs, b.key,
            )
            c.takeIf { it.key !in known }
        }

    fun plannedPlace(plan: Signal, places: List<PlaceDraft>): PlaceDraft? {
        val loc = location(plan) ?: return null
        return places.filter { it.label.isNotBlank() }
            .firstOrNull { it.label.contains(loc, ignoreCase = true) || loc.contains(it.label, ignoreCase = true) }
    }

    companion object {
        private const val MS_PER_MIN = 60_000L

        fun location(plan: Signal): String? =
            (Meta.read(plan.metaJson)["location"] ?: plan.text)?.trim()?.takeIf { it.isNotEmpty() }

        fun calendarIn(day: TimeRange, signals: List<Signal>) = signals.filter {
            it.sourceType == SourceType.CALENDAR && it.kind == SignalKind.PLANNED && it.endMs != null &&
                it.startMs < day.endMs && it.endMs > day.startMs && Meta.read(it.metaJson)["allDay"] != "true"
        }

        fun overlap(a0: Long, a1: Long, b0: Long, b1: Long): Long = (minOf(a1, b1) - maxOf(a0, b0)).coerceAtLeast(0)
    }
}
