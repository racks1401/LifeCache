package app.lifecache.domain.pipeline

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_M = 6_371_000.0
    private const val MS_PER_HOUR = 3_600_000.0
    private const val M_PER_KM = 1000.0

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun speedKmh(distanceM: Double, dtMs: Long): Double =
        if (dtMs <= 0) Double.POSITIVE_INFINITY else (distanceM / M_PER_KM) / (dtMs / MS_PER_HOUR)

    fun centroid(points: List<Pair<Double, Double>>): Pair<Double, Double> =
        points.sumOf { it.first } / points.size to points.sumOf { it.second } / points.size
}
