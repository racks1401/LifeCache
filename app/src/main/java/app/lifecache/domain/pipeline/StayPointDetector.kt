package app.lifecache.domain.pipeline

import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Signal

data class Stay(
    val startMs: Long,
    val endMs: Long,
    val lat: Double,
    val lon: Double,
    val points: List<TrackPoint>,
    val visit: Signal? = null,
) {
    val signals: List<Signal> get() = listOfNotNull(visit) + points.map { it.signal }
}

data class Trip(val startMs: Long, val endMs: Long, val points: List<TrackPoint>, val from: Stay, val to: Stay)

data class Movement(val stays: List<Stay>, val trips: List<Trip>)

class StayPointDetector(private val config: PipelineConfig) {
    private val radius = config.stayRadiusM
    private val maxGapMs = config.stayMaxPointGapMin * MS_PER_MIN
    private val minDurationMs = config.stayMinDurationMin * MS_PER_MIN

    fun detect(track: List<TrackPoint>, visits: List<Signal> = emptyList()): Movement {
        val visitStays = visits.sortedBy { it.startMs }.map { v ->
            val inside = track.filter { it.timeMs >= v.startMs && it.timeMs <= v.endMs!! }
            Stay(v.startMs, v.endMs!!, v.lat!!, v.lon!!, inside, v)
        }
        val covered = visitStays.flatMap { it.points }.toSet()
        val free = track.filter { it !in covered }
        val stays = (visitStays + pointStays(free)).sortedBy { it.startMs }
        return Movement(stays, trips(free, stays))
    }

    private fun pointStays(points: List<TrackPoint>): List<Stay> {
        val out = mutableListOf<Stay>()
        var i = 0
        while (i < points.size) {
            var j = i
            while (j + 1 < points.size &&
                dist(points[i], points[j + 1]) <= radius &&
                points[j + 1].timeMs - points[j].timeMs <= maxGapMs
            ) j++
            val window = trim(points, i, j)
            if (window != null && isStay(points, window)) {
                val members = points.subList(window.first, window.last + 1)
                val (lat, lon) = GeoMath.centroid(members.map { it.lat to it.lon })
                out += Stay(members.first().timeMs, members.last().timeMs, lat, lon, members)
                i = window.last + 1
            } else {
                i++
            }
        }
        return merge(out)
    }

    // An anchor at the edge of a place can end a stay early; the next one then starts right after.
    private fun merge(stays: List<Stay>): List<Stay> = stays.fold(mutableListOf()) { acc, s ->
        val last = acc.lastOrNull()
        if (last != null && s.startMs - last.endMs <= maxGapMs &&
            GeoMath.distanceM(last.lat, last.lon, s.lat, s.lon) <= radius
        ) {
            val members = last.points + s.points
            val (lat, lon) = GeoMath.centroid(members.map { it.lat to it.lon })
            acc[acc.lastIndex] = Stay(last.startMs, s.endMs, lat, lon, members)
        } else {
            acc += s
        }
        acc
    }

    // Points at the edges of a window are often already walking away.
    private fun trim(points: List<TrackPoint>, from: Int, to: Int): IntRange? {
        if (to <= from) return null
        val (cLat, cLon) = GeoMath.centroid((from..to).map { points[it].lat to points[it].lon })
        val limit = radius * config.stayEdgeTrimFactor
        var a = from
        var b = to
        while (a < b && GeoMath.distanceM(points[a].lat, points[a].lon, cLat, cLon) > limit) a++
        while (b > a && GeoMath.distanceM(points[b].lat, points[b].lon, cLat, cLon) > limit) b--
        return if (b > a) a..b else null
    }

    private fun isStay(points: List<TrackPoint>, window: IntRange): Boolean =
        window.count() >= config.stayMinPoints &&
            points[window.last].timeMs - points[window.first].timeMs >= minDurationMs

    private fun trips(points: List<TrackPoint>, stays: List<Stay>): List<Trip> = stays.zipWithNext().mapNotNull { (a, b) ->
        val between = points.filter { it.timeMs > a.endMs && it.timeMs < b.startMs }
        if (between.isEmpty()) return@mapNotNull null
        val times = listOf(a.endMs) + between.map { it.timeMs } + listOf(b.startMs)
        if (times.zipWithNext().any { (x, y) -> y - x > maxGapMs }) return@mapNotNull null
        Trip(a.endMs, b.startMs, between, a, b)
    }

    private fun dist(a: TrackPoint, b: TrackPoint) = GeoMath.distanceM(a.lat, a.lon, b.lat, b.lon)

    companion object {
        private const val MS_PER_MIN = 60_000L
    }
}
