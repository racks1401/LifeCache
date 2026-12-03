package app.lifecache.domain.synthetic

import app.lifecache.domain.model.RawSignal
import java.time.LocalDate
import kotlin.math.cos

data class DemoPlace(val label: String, val lat: Double, val lon: Double, val radiusM: Double)

data class TruthEvent(
    val startMs: Long,
    val endMs: Long,
    val placeLabel: String?,
    val label: String,
    // No signal shows this directly; only inference can find it.
    val hiddenFromSignals: Boolean,
)

data class SyntheticWorld(
    val signals: List<RawSignal>,
    val places: List<DemoPlace>,
    val truthEvents: List<TruthEvent>,
    val days: List<LocalDate>,
    val heroDay: LocalDate,
)

data class SyntheticConfig(
    val baseLat: Double = 12.8400,
    val baseLon: Double = 80.1500,
    val dropRate: Double = 0.0,
    val timeJitterSec: Int = 0,
    val locationNoiseM: Double = 0.0,
    val pointScatterM: Double = 8.0,

    // Hero photo EXIF is camera UTC with no offset, so it reads 5h30 early.
    val heroExifSkewMin: Int = 330,
)

internal class Geo(private val baseLat: Double, private val baseLon: Double) {
    fun lat(northM: Double) = baseLat + northM / METERS_PER_DEG_LAT
    fun lon(eastM: Double) = baseLon + eastM / (METERS_PER_DEG_LAT * cos(Math.toRadians(baseLat)))

    companion object {
        const val METERS_PER_DEG_LAT = 111_320.0
    }
}
