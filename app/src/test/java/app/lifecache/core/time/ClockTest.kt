package app.lifecache.core.time

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class ClockTest {
    @Test fun fixedClock() {
        val c = FixedClock(1234L, ZoneId.of("UTC"))
        assertEquals(1234L, c.nowMs())
        assertEquals(1234L, c.now().toEpochMilli())
        assertEquals(ZoneId.of("UTC"), c.zone())
    }
}
