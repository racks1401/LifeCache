package app.lifecache.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ModelTest {
    @Test fun dayRangeIsDstSafe() {
        val berlin = ZoneId.of("Europe/Berlin")
        // 2026-03-29: clocks go forward, the day has 23 hours.
        assertEquals(23 * 3_600_000L, TimeRange.ofDay(LocalDate.of(2026, 3, 29), berlin).durationMs)
        assertEquals(24 * 3_600_000L, TimeRange.ofDay(LocalDate.of(2026, 11, 26), berlin).durationMs)
    }

    @Test fun rangeHelpers() {
        val r = TimeRange(10, 20)
        assertTrue(10L in r)
        assertFalse(20L in r)
        assertTrue(r.overlaps(TimeRange(19, 30)))
        assertFalse(r.overlaps(TimeRange(20, 30)))
        val zone = ZoneId.of("UTC")
        val days = TimeRange.ofDays(LocalDate.of(2026, 12, 3), 14, zone)
        assertEquals(14 * 86_400_000L, days.durationMs)
    }

    @Test fun bands() {
        val c = PipelineConfig()
        assertEquals(ConfidenceBand.HIGH, c.band(0.75))
        assertEquals(ConfidenceBand.MEDIUM, c.band(0.5))
        assertEquals(ConfidenceBand.LOW, c.band(0.49))
    }

    @Test fun configMatchesSpecDefaults() {
        val c = PipelineConfig()
        assertEquals(0.70, c.inferredConfidenceCap, 0.0)
        assertEquals(SourceType.entries.toSet(), c.sourceWeight.keys)
        assertEquals(TimestampSource.entries.toSet(), c.timestampQuality.keys)
    }

    @Test fun modeProvenances() {
        assertEquals(listOf(Provenance.DEMO), DataMode.DEMO.provenances())
        assertEquals(listOf(Provenance.REAL, Provenance.IMPORTED), DataMode.REAL.provenances())
    }
}
