package app.lifecache.domain.synthetic

import app.lifecache.core.time.FixedClock
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

class SyntheticGeneratorTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 3) // a Thursday
    private val now = LocalDateTime.of(today, LocalTime.of(15, 0)).atZone(zone).toInstant().toEpochMilli()
    private val clock = FixedClock(now, zone)
    private val hero = LocalDate.of(2026, 11, 26)

    private fun world(seed: Long = 7L, config: SyntheticConfig = SyntheticConfig()) =
        SyntheticGenerator(seed, clock, zone, config).generate()

    private fun at(date: LocalDate, h: Int, m: Int, s: Int = 0) =
        LocalDateTime.of(date, LocalTime.of(h, m, s)).atZone(zone).toInstant().toEpochMilli()

    private fun List<RawSignal>.on(date: LocalDate) = filter {
        Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() == date
    }

    private fun meters(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val dy = (aLat - bLat) * 111_320.0
        val dx = (aLon - bLon) * 111_320.0 * cos(aLat * PI / 180)
        return sqrt(dx * dx + dy * dy)
    }

    @Test fun deterministic() {
        assertEquals(world(), world())
    }

    @Test fun differentSeedChangesScatter() {
        assertNotEquals(world(1).signals, world(2).signals)
    }

    @Test fun heroDayIsLastThursday() {
        assertEquals(hero, SyntheticGenerator.lastThursday(today))
        assertEquals(LocalDate.of(2026, 11, 26), SyntheticGenerator.lastThursday(LocalDate.of(2026, 11, 27)))
        assertEquals(LocalDate.of(2026, 11, 19), SyntheticGenerator.lastThursday(LocalDate.of(2026, 11, 26)))
        val w = world()
        assertEquals(hero, w.heroDay)
        assertEquals(hero.minusDays(3), w.days.first())
        assertEquals(today, w.days.last())
    }

    @Test fun allEightSourcesPresentAndTaggedDemo() {
        val w = world()
        assertEquals(SourceType.entries.toSet(), w.signals.map { it.sourceType }.toSet())
        assertTrue(w.signals.all { it.provenance == Provenance.DEMO })
        assertEquals(w.signals.size, w.signals.map { it.externalId }.toSet().size)
        assertEquals(listOf("Canteen", "Hostel", "Library", "Seminar Hall"), w.places.map { it.label }.sorted())
    }

    @Test fun nothingAfterNow() {
        val w = world()
        assertTrue(w.signals.all { it.startMs <= now && (it.endMs ?: it.startMs) <= now })
        assertTrue(w.truthEvents.all { it.startMs <= now && it.endMs <= now })
    }

    @Test fun heroDaySignals() {
        val day = world().signals.on(hero)
        fun one(type: SourceType, h: Int, m: Int, s: Int = 0) =
            day.single { it.sourceType == type && it.startMs == at(hero, h, m, s) }

        assertEquals("Presentation_final.pdf", one(SourceType.DOCUMENT, 9, 31).title)
        assertEquals(at(hero, 10, 2), one(SourceType.APP_ACTIVITY, 9, 40).endMs)
        assertEquals(at(hero, 10, 47), one(SourceType.APP_ACTIVITY, 10, 44).endMs)

        val shot = one(SourceType.SCREENSHOT, 9, 44)
        val dup = one(SourceType.SCREENSHOT, 9, 44, 10)
        assertEquals("Project Presentation - Final Review", shot.text)
        assertEquals(shot.contentHash, dup.contentHash)

        val voice = one(SourceType.VOICE_NOTE, 10, 3)
        assertEquals(TimestampSource.FILE_MTIME, voice.timeSource)
        assertEquals((4 * 60 + 12) * 1000L, voice.endMs!! - voice.startMs)

        val photo = one(SourceType.PHOTO, 10, 21, 34)
        assertEquals(TimestampSource.MEDIASTORE_TAKEN, photo.timeSource)
        val exif = photo.timeCandidates.single { it.source == TimestampSource.EXIF_NO_OFFSET }
        assertEquals(at(hero, 4, 51, 34), exif.epochMs)
        assertEquals(at(hero, 10, 21, 34), photo.timeCandidates.single { it.source == TimestampSource.FILENAME }.epochMs)
        assertTrue(photo.lat != null)
        assertTrue(one(SourceType.PHOTO, 12, 0).lat != null)

        val msg = one(SourceType.MESSAGE, 10, 45)
        assertEquals("Project Group", msg.title)
        assertEquals("Presentation_final.pdf (file attached)", msg.text)

        val plans = day.filter { it.sourceType == SourceType.CALENDAR }.sortedBy { it.startMs }
        assertEquals(listOf("Project Presentation", "Team sync"), plans.map { it.title })
        assertEquals(listOf("Seminar Hall", "Library"), plans.map { it.text })
        assertTrue(plans.all { it.kind == SignalKind.PLANNED })
        assertEquals(at(hero, 10, 30), plans[0].endMs)
    }

    @Test fun heroDayLocationTrack() {
        val w = world()
        val pts = w.signals.on(hero).filter { it.sourceType == SourceType.LOCATION }
        val places = w.places.associateBy { it.label }
        val outlier = pts.single { it.startMs == at(hero, 10, 10) && it.accuracyM == 1800.0 }
        val hall = places.getValue("Seminar Hall")
        assertTrue(meters(outlier.lat!!, outlier.lon!!, hall.lat, hall.lon) > 11_000)

        val hostel = places.getValue("Hostel")
        assertTrue(pts.any { it.startMs == at(hero, 8, 41) && meters(it.lat!!, it.lon!!, hostel.lat, hostel.lon) < 20 })
        assertTrue(pts.any { it.startMs == at(hero, 9, 12) && meters(it.lat!!, it.lon!!, hall.lat, hall.lon) < 20 })
        assertTrue(pts.any { it.startMs == at(hero, 11, 15) })
        assertTrue(pts.any { it.startMs == at(hero, 11, 52) })
        // Gap: no points between the canteen and 17:20 at the hostel.
        assertTrue(pts.none { it.startMs > at(hero, 11, 52) && it.startMs < at(hero, 17, 20) })
        assertTrue(pts.any { it.startMs == at(hero, 17, 20) && meters(it.lat!!, it.lon!!, hostel.lat, hostel.lon) < 20 })
        // Inside the Seminar Hall stay, good points are at most 5 min apart.
        val hallPts = pts.filter { it.startMs in at(hero, 9, 12)..at(hero, 11, 15) && it.accuracyM!! < 100 }
        assertTrue(hallPts.zipWithNext().all { (a, b) -> b.startMs - a.startMs <= 5 * 60_000 })
    }

    @Test fun hiddenTruthEvents() {
        val hidden = world().truthEvents.filter { it.hiddenFromSignals }.map { it.label }
        assertTrue("Project Presentation" in hidden)
        assertTrue("Walk to Library" in hidden)
        assertTrue("Stayed at Library" in hidden)
    }

    @Test fun weekdayPatterns() {
        val s = world().signals
        val wed = s.on(hero.minusDays(1))
        val libPhotos = wed.filter { it.sourceType == SourceType.PHOTO }
        assertEquals(listOf(at(hero.minusDays(1), 14, 0), at(hero.minusDays(1), 14, 50)), libPhotos.map { it.startMs })
        assertTrue(wed.none { it.sourceType == SourceType.LOCATION && it.startMs in libPhotos[0].startMs..libPhotos[1].startMs })
        assertEquals(2, s.on(hero.plusDays(1)).size) // Friday
        assertEquals(0, s.on(hero.plusDays(3)).size) // Sunday
        assertTrue(s.on(hero.plusDays(2)).count { it.sourceType == SourceType.MESSAGE } >= 3) // Saturday
        assertTrue(s.on(today).isNotEmpty())
    }

    @Test fun noiseKnobsAreDeterministic() {
        val noisy = SyntheticConfig(dropRate = 0.2, timeJitterSec = 60, locationNoiseM = 30.0)
        val a = world(config = noisy)
        assertEquals(a, world(config = noisy))
        assertTrue(a.signals.size < world().signals.size)
    }
}
