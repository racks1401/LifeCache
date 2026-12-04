package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.util.Meta
import kotlin.math.roundToInt

data class TrackPoint(val signal: Signal, val lat: Double, val lon: Double, val accuracyM: Double?) {
    val timeMs: Long get() = signal.startMs
}

data class FilteredTrack(val kept: List<TrackPoint>, val dropped: List<TrackPoint>, val contradictions: List<DraftContradiction>)

class OutlierFilter(private val config: PipelineConfig, private val text: EventText) {

    fun buildTrack(signals: List<Signal>): List<TrackPoint> = signals
        .filter { it.lat != null && it.lon != null }
        .filter { it.sourceType == SourceType.LOCATION || it.sourceType == SourceType.PHOTO || it.sourceType == SourceType.SCREENSHOT }
        .filterNot { isVisit(it) }
        .map { TrackPoint(it, it.lat!!, it.lon!!, it.accuracyM) }
        .sortedWith(compareBy({ it.timeMs }, { it.signal.id }))

    fun filter(track: List<TrackPoint>): FilteredTrack {
        val kept = mutableListOf<TrackPoint>()
        val dropped = mutableListOf<TrackPoint>()
        val contradictions = mutableListOf<DraftContradiction>()
        track.forEachIndexed { i, p ->
            val prev = kept.lastOrNull()
            val next = track.getOrNull(i + 1)
            val speedPrev = prev?.let { speed(it, p) } ?: 0.0
            val speedNext = next?.let { speed(p, it) } ?: 0.0
            val inaccurate = (p.accuracyM ?: 0.0) > config.outlierAccuracyM
            if (inaccurate && (speedPrev > config.maxSpeedKmh || speedNext > config.maxSpeedKmh)) {
                dropped += p
                contradictions += DraftContradiction(
                    ContradictionType.LOCATION_OUTLIER, p.signal.id, prev?.signal?.id, config.outlierSeverity, Resolution.AUTO,
                    text.outlier(p.accuracyM?.roundToInt() ?: 0, maxOf(speedPrev, speedNext).capped()),
                    Meta.of("accuracyM" to p.accuracyM, "speedKmh" to maxOf(speedPrev, speedNext).capped()),
                    p.timeMs,
                )
                return@forEachIndexed
            }
            if (prev != null && isAccurate(prev) && isAccurate(p) && speedPrev > config.maxSpeedKmh && beyondAccuracy(prev, p)) {
                val dist = GeoMath.distanceM(prev.lat, prev.lon, p.lat, p.lon)
                val severity = (speedPrev / config.maxSpeedKmh / 2).coerceIn(config.impossibleTravelMinSeverity, 1.0)
                contradictions += DraftContradiction(
                    ContradictionType.IMPOSSIBLE_TRAVEL, prev.signal.id, p.signal.id, severity, Resolution.PENDING,
                    text.impossibleTravel(dist.roundToInt(), ((p.timeMs - prev.timeMs) / MS_PER_MIN).toInt(), speedPrev.capped()),
                    Meta.of("distanceM" to dist.roundToInt(), "speedKmh" to speedPrev.capped()),
                    p.timeMs,
                )
            }
            kept += p
        }
        return FilteredTrack(kept, dropped, contradictions)
    }

    private fun speed(a: TrackPoint, b: TrackPoint): Double =
        GeoMath.speedKmh(GeoMath.distanceM(a.lat, a.lon, b.lat, b.lon), b.timeMs - a.timeMs)

    private fun isAccurate(p: TrackPoint) = (p.accuracyM ?: 0.0) <= config.outlierAccuracyM

    // Two fixes closer than their combined accuracy can be the same place even a second apart.
    private fun beyondAccuracy(a: TrackPoint, b: TrackPoint): Boolean =
        GeoMath.distanceM(a.lat, a.lon, b.lat, b.lon) > (a.accuracyM ?: 0.0) + (b.accuracyM ?: 0.0)

    private fun Double.capped(): Int = if (isInfinite()) Int.MAX_VALUE else roundToInt()

    companion object {
        private const val MS_PER_MIN = 60_000L
        const val SEGMENT_KEY = "segment"
        const val SEGMENT_VISIT = "visit"

        fun isVisit(s: Signal): Boolean =
            s.sourceType == SourceType.LOCATION && s.endMs != null && Meta.read(s.metaJson)[SEGMENT_KEY] == SEGMENT_VISIT
    }
}
