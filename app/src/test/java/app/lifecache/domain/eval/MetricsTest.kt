package app.lifecache.domain.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsTest {
    private val min = 60_000L
    private fun span(a: Long, b: Long, place: String? = "A") = Interval(a * min, b * min, place)

    @Test fun matchNeedsHalfOverlapAndSamePlace() {
        assertTrue(Metrics.matches(span(0, 10), span(0, 10)))
        assertTrue(Metrics.matches(span(0, 10), span(5, 15)))
        assertFalse(Metrics.matches(span(0, 10), span(6, 16)))
        assertFalse(Metrics.matches(span(0, 100), span(0, 10)))
        assertFalse(Metrics.matches(span(0, 10), span(0, 10, "B")))
        assertTrue(Metrics.matches(span(0, 10, null), span(0, 10, null)))
    }

    @Test fun boundaryErrorIsMeanOfBothEnds() {
        val pairs = listOf(span(0, 10) to span(2, 10), span(20, 30) to span(20, 36))
        assertEquals((1.0 + 3.0) / 2, Metrics.boundaryErrorMin(pairs), 1e-9)
        assertEquals(0.0, Metrics.boundaryErrorMin(emptyList()), 1e-9)
    }

    @Test fun calibrationError() {
        val items = listOf(Scored(0.9, true), Scored(0.9, false), Scored(0.5, true), Scored(0.5, true))
        assertEquals((0.4 * 2 + 0.5 * 2) / 4, Metrics.expectedCalibrationError(items), 1e-9)
        assertEquals(0.0, Metrics.expectedCalibrationError(listOf(Scored(1.0, true))), 1e-9)
        assertEquals(1, Metrics.reliability(listOf(Scored(1.0, true))).last().count)
    }

    @Test fun ratioOfNothingIsZero() = assertEquals(0.0, Metrics.ratio(0, 0), 1e-9)
}
