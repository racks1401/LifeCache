package app.lifecache.domain.query

import app.lifecache.core.time.FixedClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

class QueryParserTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 2)
    private val parser = QueryParser(FixedClock(LocalDateTime.of(today, LocalTime.of(10, 0)).atZone(zone).toInstant().toEpochMilli(), zone), Locale.ENGLISH)

    private fun ms(d: LocalDate, h: Int = 0) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()

    private fun day(q: String, expected: LocalDate) {
        val p = parser.parse(q)
        assertEquals(q, ms(expected), p.range.startMs)
        assertEquals(q, ms(expected.plusDays(1)), p.range.endMs)
        assertTrue(q, p.assumptions.isEmpty())
    }

    private fun span(q: String, from: LocalDate, fromHour: Int, to: LocalDate, toHour: Int) {
        val p = parser.parse(q)
        assertEquals(q, ms(from, fromHour), p.range.startMs)
        assertEquals(q, ms(to, toHour), p.range.endMs)
    }

    private val nov26 = LocalDate.of(2026, 11, 26)

    @Test fun lastThursday() = day("last Thursday", nov26)
    @Test fun heroQuestion() {
        val p = parser.parse("What happened during my college presentation last Thursday?")
        assertEquals(ms(nov26), p.range.startMs)
        assertEquals(ms(nov26.plusDays(1)), p.range.endMs)
        assertEquals(listOf("college", "presentation"), p.keywords)
        assertTrue(p.assumptions.isEmpty())
    }
    @Test fun yesterday() = day("yesterday", LocalDate.of(2026, 12, 1))
    @Test fun dayBeforeYesterday() = day("day before yesterday", LocalDate.of(2026, 11, 30))
    @Test fun thisMorning() = span("this morning", today, 5, today, 12)
    @Test fun lastNight() = span("last night", LocalDate.of(2026, 12, 1), 21, today, 5)
    @Test fun bareFriday() = day("Friday", LocalDate.of(2026, 11, 27))
    @Test fun bareWednesdayIsToday() = day("Wednesday", today)
    @Test fun lastWednesday() = day("last Wednesday", LocalDate.of(2026, 11, 25))
    @Test fun threeDaysAgo() = day("3 days ago", LocalDate.of(2026, 11, 29))
    @Test fun dayMonth() = day("26 Nov", nov26)
    @Test fun slashDate() = day("26/11", nov26)
    @Test fun slashDateWithYear() = day("26/11/2026", nov26)
    @Test fun monthDay() = day("Nov 26", nov26)
    @Test fun fullMonth() = day("1 December", LocalDate.of(2026, 12, 1))
    @Test fun lastWeek() = span("last week", LocalDate.of(2026, 11, 23), 0, LocalDate.of(2026, 11, 30), 0)
    @Test fun thisWeek() = span("this week", LocalDate.of(2026, 11, 30), 0, today.plusDays(1), 0)
    @Test fun betweenHoursYesterday() = span("between 9 and 11 yesterday", LocalDate.of(2026, 12, 1), 9, LocalDate.of(2026, 12, 1), 11)
    @Test fun thursdayMorning() = span("Thursday morning", nov26, 5, nov26, 12)
    @Test fun todayAfternoon() = span("today afternoon", today, 12, today, 17)
    @Test fun noTimeAssumesToday() {
        val p = parser.parse("what did I do")
        assertEquals(ms(today), p.range.startMs)
        assertEquals(listOf(Assumption.ASSUMED_TODAY), p.assumptions)
        assertTrue(p.keywords.isEmpty())
    }
    @Test fun punctuationAndCase() = day("YESTERDAY???", LocalDate.of(2026, 12, 1))
    @Test fun extraWords() {
        val p = parser.parse("Please show me the day before yesterday, my lab")
        assertEquals(ms(LocalDate.of(2026, 11, 30)), p.range.startMs)
        assertEquals(listOf("lab"), p.keywords)
    }
    @Test fun fromToWithAmPm() = span("from 9am to 11am on 26 Nov", nov26, 9, nov26, 11)
    @Test fun pmRange() = span("between 2pm and 4pm yesterday", LocalDate.of(2026, 12, 1), 14, LocalDate.of(2026, 12, 1), 16)
    @Test fun ordinalDate() = day("on the 1st of December", LocalDate.of(2026, 12, 1))
    @Test fun futureDateMeansLastYear() = day("25 Dec", LocalDate.of(2025, 12, 25))
    @Test fun shortWeekday() = day("thu", nov26)
    @Test fun thisThursdayIsThisWeek() = day("this Thursday", LocalDate.of(2026, 12, 3))
    @Test fun eveningOnly() = span("this evening", today, 17, today, 21)
    @Test fun tonight() = span("tonight", today, 21, today.plusDays(1), 5)
    @Test fun placeHint() {
        val p = parser.parse("What did I do at the library yesterday?")
        assertEquals("library", p.placeHint)
        assertEquals(listOf("library"), p.keywords)
    }
    @Test fun noPlaceHint() = assertNull(parser.parse("yesterday").placeHint)
    @Test fun twoDigitYear() = day("26/11/26", nov26)
    @Test fun keywordsDropTimeWords() {
        val p = parser.parse("What happened in the canteen this morning")
        assertEquals(listOf("canteen"), p.keywords)
    }
}
