package app.lifecache.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class FilenameTimestampTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int) =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toInstant().toEpochMilli()

    @Test fun img() = assertEquals(ms(2026, 11, 26, 10, 21, 34), FilenameTimestamp.parse("IMG_20261126_102134.jpg", zone))
    @Test fun pixel() = assertEquals(ms(2026, 11, 26, 10, 21, 34), FilenameTimestamp.parse("PXL_20261126_102134567.jpg", zone))
    @Test fun video() = assertEquals(ms(2026, 11, 26, 10, 21, 34), FilenameTimestamp.parse("VID_20261126_102134.mp4", zone))
    @Test fun screenshotCompact() = assertEquals(ms(2026, 11, 26, 9, 44, 0), FilenameTimestamp.parse("Screenshot_20261126-094400.png", zone))
    @Test fun screenshotDashed() =
        assertEquals(ms(2026, 11, 26, 9, 44, 10), FilenameTimestamp.parse("Screenshot_2026-11-26-09-44-10-123_com.example.png", zone))

    @Test fun unknownNames() {
        assertNull(FilenameTimestamp.parse("holiday.jpg", zone))
        assertNull(FilenameTimestamp.parse("IMG_20261399_102134.jpg", zone))
    }
}
