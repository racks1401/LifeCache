package app.lifecache.domain.util

import app.lifecache.domain.model.TimestampSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ExifTimeTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    @Test fun withOffset() {
        val c = ExifTime.parse("2026:11:26 10:21:34", "+05:30", ZoneId.of("UTC"))!!
        assertEquals(TimestampSource.EXIF_OFFSET, c.source)
        assertEquals(Instant.parse("2026-11-26T04:51:34Z").toEpochMilli(), c.epochMs)
    }

    @Test fun withoutOffsetUsesDeviceZone() {
        val c = ExifTime.parse("2026:11:26 04:51:34", null, zone)!!
        assertEquals(TimestampSource.EXIF_NO_OFFSET, c.source)
        assertEquals(Instant.parse("2026-11-25T23:21:34Z").toEpochMilli(), c.epochMs)
    }

    @Test fun garbage() {
        assertNull(ExifTime.parse(null, null, zone))
        assertNull(ExifTime.parse("not a date", null, zone))
        assertEquals(TimestampSource.EXIF_NO_OFFSET, ExifTime.parse("2026:11:26 04:51:34", "bad", zone)!!.source)
    }
}
