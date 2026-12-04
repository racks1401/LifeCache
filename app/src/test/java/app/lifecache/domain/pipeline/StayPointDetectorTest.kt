package app.lifecache.domain.pipeline

import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Signal
import app.lifecache.domain.pipeline.Fixtures.east
import app.lifecache.domain.pipeline.Fixtures.north
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StayPointDetectorTest {
    private val config = PipelineConfig()
    private val detector = StayPointDetector(config)
    private val filter = OutlierFilter(config, PlainText)
    private val t0 = Fixtures.at(Fixtures.hero, 9, 0)
    private val min = 60_000L

    private fun detect(points: List<Signal>) = detector.detect(filter.buildTrack(points))

    @Test fun standingStillIsOneStay() {
        val points = (0..12).map { Fixtures.point(it + 1L, t0 + it * 5 * min, north(0.0), east(0.0)) }
        val stays = detect(points).stays
        assertEquals(1, stays.size)
        assertEquals(t0, stays.single().startMs)
        assertEquals(t0 + 60 * min, stays.single().endMs)
    }

    @Test fun walkingPastAPlaceIsNotAStay() {
        val points = (0..30).map { Fixtures.point(it + 1L, t0 + it * min, north(it * 83.0), east(0.0)) }
        assertTrue(detect(points).stays.isEmpty())
    }

    @Test fun jitterInsideTheRadiusStaysOneStay() {
        val random = Random(3)
        val points = (0..24).map {
            Fixtures.point(it + 1L, t0 + it * 3 * min, north(random.nextDouble(-50.0, 50.0)), east(random.nextDouble(-50.0, 50.0)), acc = 40.0)
        }
        val stays = detect(points).stays
        assertEquals(1, stays.size)
        assertEquals(points.size, stays.single().points.size)
    }

    @Test fun twoPhotosFiftyMinutesApartAreNotAStay() {
        val points = listOf(
            Fixtures.point(1, t0, north(0.0), east(0.0)),
            Fixtures.point(2, t0 + 50 * min, north(5.0), east(5.0)),
        )
        assertTrue(detect(points).stays.isEmpty())
    }

    @Test fun tripBetweenTwoStays() {
        val a = (0..4).map { Fixtures.point(it + 1L, t0 + it * 5 * min, north(0.0), east(0.0)) }
        val walk = (1..5).map { Fixtures.point(10L + it, t0 + 20 * min + it * 3 * min, north(it * 200.0), east(0.0)) }
        val b = (0..4).map { Fixtures.point(20L + it, t0 + 38 * min + it * 5 * min, north(1200.0), east(0.0)) }
        val movement = detect(a + walk + b)
        assertEquals(2, movement.stays.size)
        assertEquals(1, movement.trips.size)
        assertEquals(t0 + 20 * min, movement.trips.single().startMs)
        assertEquals(t0 + 38 * min, movement.trips.single().endMs)
    }

    @Test fun inaccurateFarPointIsDropped() {
        val good = (0..6).map { Fixtures.point(it + 1L, t0 + it * 5 * min, north(0.0), east(0.0)) }
        val bad = Fixtures.point(99, t0 + 12 * min, north(12_000.0), east(0.0), acc = 1800.0)
        val result = filter.filter(filter.buildTrack(good + bad))
        assertEquals(listOf(99L), result.dropped.map { it.signal.id })
        assertEquals(1, result.contradictions.size)
    }
}
