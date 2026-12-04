package app.lifecache.domain.pipeline

import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Place
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class PlaceAssignment(val places: List<PlaceDraft>, val placeOf: Map<Stay, Int>)

class PlaceLabeler(private val config: PipelineConfig, private val text: EventText, private val zone: ZoneId) {
    private val eps = config.placeClusterRadiusM

    fun label(stays: List<Stay>, existing: List<Place>): PlaceAssignment {
        val drafts = existing.sortedBy { it.id }.mapIndexed { i, p ->
            PlaceDraft(i, p.id, p.label, p.centerLat, p.centerLon, p.radiusM, p.visitCount, p.labelSource)
        }.toMutableList()
        val placeOf = mutableMapOf<Stay, Int>()
        val unmatched = mutableListOf<Stay>()
        for (stay in stays.sortedBy { it.startMs }) {
            val nearest = drafts.filter { dist(stay, it) <= maxOf(eps, it.radiusM) }.minByOrNull { dist(stay, it) }
            if (nearest != null) placeOf[stay] = nearest.key else unmatched += stay
        }
        for (cluster in cluster(unmatched)) {
            val (lat, lon) = GeoMath.centroid(cluster.map { it.lat to it.lon })
            val key = drafts.size
            // Chained clusters reach past eps, so the radius covers every member and they match again next run.
            val radius = maxOf(eps, cluster.maxOf { GeoMath.distanceM(it.lat, it.lon, lat, lon) })
            drafts += PlaceDraft(key, null, "", lat, lon, radius, cluster.size, LabelSource.AUTO)
            cluster.forEach { placeOf[it] = key }
        }
        val visits = placeOf.entries.groupBy({ it.value }, { it.key })
        val counted = drafts.map { d -> visits[d.key]?.let { d.copy(visitCount = it.size) } ?: d }
        return PlaceAssignment(autoLabels(counted, visits), placeOf)
    }

    private fun cluster(stays: List<Stay>): List<List<Stay>> {
        val assigned = mutableSetOf<Stay>()
        val out = mutableListOf<List<Stay>>()
        for (seed in stays) {
            if (seed in assigned) continue
            if (neighbors(seed, stays).size < config.placeMinVisits) continue
            val members = mutableListOf<Stay>()
            val queue = ArrayDeque(listOf(seed))
            assigned += seed
            while (queue.isNotEmpty()) {
                val s = queue.removeFirst()
                members += s
                val near = neighbors(s, stays)
                if (near.size < config.placeMinVisits) continue
                near.filter { it !in assigned }.forEach { assigned += it; queue += it }
            }
            out += members.sortedBy { it.startMs }
        }
        return out
    }

    private fun neighbors(s: Stay, all: List<Stay>) = all.filter { GeoMath.distanceM(s.lat, s.lon, it.lat, it.lon) <= eps }

    private fun autoLabels(drafts: List<PlaceDraft>, visits: Map<Int, List<Stay>>): List<PlaceDraft> {
        val auto = drafts.filter { it.labelSource == LabelSource.AUTO }
        val nights = auto.associate { it.key to visits[it.key].orEmpty().flatMap(::nightsCovered).toSet().size }
        val home = auto.filter { nights.getValue(it.key) >= config.homeMinNights }
            .maxWithOrNull(compareBy<PlaceDraft> { nights.getValue(it.key) }.thenByDescending { it.key })?.key
        val daytime = auto.filter { it.key != home }
            .associate { it.key to visits[it.key].orEmpty().count(::isWeekdayDaytime) }
        val campus = daytime.filter { it.value > 0 }.entries
            .maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })?.key
        var n = 0
        return drafts.map { d ->
            when {
                d.labelSource == LabelSource.USER -> d
                d.key == home -> d.copy(label = text.placeHome())
                d.key == campus -> d.copy(label = text.placeCampus())
                else -> d.copy(label = text.placeNumbered(++n))
            }
        }
    }

    private fun nightsCovered(s: Stay): List<LocalDate> {
        val first = local(s.startMs).toLocalDate().minusDays(1)
        val last = local(s.endMs).toLocalDate()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.filter { d ->
            val nightStart = d.atTime(config.nightStartHour, 0).atZone(zone).toInstant().toEpochMilli()
            val nightEnd = d.plusDays(1).atTime(config.nightEndHour, 0).atZone(zone).toInstant().toEpochMilli()
            s.startMs < nightEnd && s.endMs > nightStart
        }.toList()
    }

    private fun isWeekdayDaytime(s: Stay): Boolean {
        val start = local(s.startMs)
        if (start.dayOfWeek == DayOfWeek.SATURDAY || start.dayOfWeek == DayOfWeek.SUNDAY) return false
        val d = start.toLocalDate()
        val dayStart = d.atTime(config.daytimeStartHour, 0).atZone(zone).toInstant().toEpochMilli()
        val dayEnd = d.atTime(config.daytimeEndHour, 0).atZone(zone).toInstant().toEpochMilli()
        return s.startMs < dayEnd && s.endMs > dayStart
    }

    private fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)

    private fun dist(s: Stay, p: PlaceDraft) = GeoMath.distanceM(s.lat, s.lon, p.centerLat, p.centerLon)
}
