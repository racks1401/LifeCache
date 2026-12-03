package app.lifecache.domain.synthetic

import app.lifecache.domain.model.RawSignal
import java.time.LocalDate
import kotlin.math.cos

/** A demo place. Coordinates are synthetic offsets from a base point, not a real location. */
data class DemoPlace(val label: String, val lat: Double, val lon: Double, val radiusM: Double)

/**
 * What really happened, for scoring the pipeline later.
 * [hiddenFromSignals] = no signal states this directly; only inference can find it.
 */
data class TruthEvent(
    val startMs: Long,
    val endMs: Long,
    val placeLabel: String?,
    val label: String,
    val hiddenFromSignals: Boolean,
)

data class SyntheticWorld(
    val signals: List<RawSignal>,
    val places: List<DemoPlace>,
    val truthEvents: List<TruthEvent>,
    val days: List<LocalDate>,
    val heroDay: LocalDate,
)

/**
 * Generator settings. Noise knobs default to zero for the demo; the evaluator
 * (later step) turns them up.
 */
data class SyntheticConfig(
    val baseLat: Double = 12.8400,
    val baseLon: Double = 80.1500,
    val dropRate: Double = 0.0,
    val timeJitterSec: Int = 0,
    val locationNoiseM: Double = 0.0,
    /** Deterministic scatter of every location point around its true position. */
    val pointScatterM: Double = 8.0,
    /** Camera clock skew of the hero-day photo: EXIF written as UTC wall clock with no offset (+5h30). */
    val heroExifSkewMin: Int = 330,
)

/** Offsets in meters from the base point, converted to lat/lon with an equirectangular approximation. */
internal class Geo(private val baseLat: Double, private val baseLon: Double) {
    fun lat(northM: Double) = baseLat + northM / METERS_PER_DEG_LAT
    fun lon(eastM: Double) = baseLon + eastM / (METERS_PER_DEG_LAT * cos(Math.toRadians(baseLat)))

    companion object {
        const val METERS_PER_DEG_LAT = 111_320.0
    }
}
