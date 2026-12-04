package app.lifecache.domain.importer

import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.pipeline.OutlierFilter
import app.lifecache.domain.util.Meta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.time.OffsetDateTime
import java.time.ZoneId

class LocationHistoryParserTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    private fun parse(name: String): List<RawSignal> {
        val out = mutableListOf<RawSignal>()
        javaClass.getResourceAsStream("/import/$name")!!.reader().use { LocationHistoryParser(zone).parse(it) { s -> out += s } }
        return out
    }

    private fun ms(text: String) = OffsetDateTime.parse(text).toInstant().toEpochMilli()

    @Test fun legacyRecords() {
        val points = parse("records.json")
        assertEquals(3, points.size)
        val first = points.first()
        assertEquals(12.84, first.lat!!, 1e-9)
        assertEquals(80.15, first.lon!!, 1e-9)
        assertEquals(12.0, first.accuracyM!!, 1e-9)
        assertEquals(ms("2026-11-26T03:10:00Z"), first.startMs)
        assertEquals(1795670100000L, points[1].startMs)
        assertTrue(points.all { it.sourceType == SourceType.LOCATION && it.provenance == Provenance.IMPORTED })
    }

    @Test fun onDeviceTimeline() = checkTimeline(parse("timeline_android.json"), withRaw = true)

    @Test fun iosTimeline() = checkTimeline(parse("timeline_ios.json"), withRaw = false)

    private fun checkTimeline(signals: List<RawSignal>, withRaw: Boolean) {
        val visits = signals.filter { Meta.read(it.metaJson)[OutlierFilter.SEGMENT_KEY] == OutlierFilter.SEGMENT_VISIT }
        assertEquals(1, visits.size)
        val visit = visits.single()
        assertEquals(ms("2026-11-26T10:00:00+05:30"), visit.startMs)
        assertEquals(ms("2026-11-26T12:00:00+05:30"), visit.endMs)
        assertEquals(12.846288, visit.lat!!, 1e-6)
        val points = signals - visit
        assertEquals(if (withRaw) 5 else 4, points.size)
        assertEquals(ms("2026-11-26T09:05:00+05:30"), points.minOf { it.startMs })
        assertTrue(points.any { it.startMs == ms("2026-11-26T12:15:00+05:30") })
        assertEquals(signals.size, signals.map { it.externalId }.toSet().size)
    }

    @Test(expected = UnknownFormatException::class)
    fun wrongJsonIsRejected() {
        parse("not_location.json")
    }

    @Test(expected = UnknownFormatException::class)
    fun notJsonIsRejected() {
        LocationHistoryParser(zone).parse(StringReader("hello, this is a chat")) {}
    }

    @Test(expected = UnknownFormatException::class)
    fun truncatedJsonIsRejected() {
        LocationHistoryParser(zone).parse(StringReader("""{"locations": [{"latitudeE7": 1""")) {}
    }
}
