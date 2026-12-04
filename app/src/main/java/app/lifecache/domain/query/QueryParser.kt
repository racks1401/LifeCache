package app.lifecache.domain.query

import app.lifecache.core.time.Clock
import app.lifecache.domain.model.TimeRange
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class DayPart(val startHour: Int, val endHour: Int) {
    MORNING(5, 12), AFTERNOON(12, 17), EVENING(17, 21), NIGHT(21, 5)
}

enum class Assumption { ASSUMED_TODAY }

// What the parser understood, so the UI can phrase it in the user's language.
data class QuerySpan(
    val from: LocalDate,
    val to: LocalDate,
    val part: DayPart? = null,
    val fromTime: LocalTime? = null,
    val toTime: LocalTime? = null,
)

data class ParsedQuery(
    val text: String,
    val range: TimeRange,
    val span: QuerySpan,
    val keywords: List<String>,
    val placeHint: String?,
    val assumptions: List<Assumption>,
) {
    val interpretation: String get() = buildString {
        append(span.from)
        if (span.to != span.from) append(" to ").append(span.to)
        span.part?.let { append(", ").append(it.name.lowercase()) }
        if (span.fromTime != null) append(", ").append(span.fromTime).append('-').append(span.toTime)
        if (keywords.isNotEmpty()) append(", focus: ").append(keywords.joinToString(" "))
    }
}

class QueryParser(private val clock: Clock, locale: Locale = Locale.getDefault()) {
    private val zone get() = clock.zone()
    private val weekdays: Map<String, DayOfWeek> = DayOfWeek.entries.flatMap { d ->
        listOf(Locale.ENGLISH, locale).flatMap { l ->
            listOf(d.getDisplayName(TextStyle.FULL, l), d.getDisplayName(TextStyle.SHORT, l))
        }.map { it.lowercase(locale).trimEnd('.') to d }
    }.toMap()
    private val months: Map<String, Month> = Month.entries.flatMap { m ->
        listOf(Locale.ENGLISH, locale).flatMap { l ->
            listOf(m.getDisplayName(TextStyle.FULL, l), m.getDisplayName(TextStyle.SHORT, l))
        }.map { it.lowercase(locale).trimEnd('.') to m } + (if (m == Month.SEPTEMBER) listOf("sept" to m) else emptyList())
    }.toMap()
    private val dayAlt = weekdays.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val monthAlt = months.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    fun parse(input: String): ParsedQuery {
        val today = clock.now().atZone(zone).toLocalDate()
        var text = " " + normalize(input) + " "
        var from: LocalDate? = null
        var to: LocalDate? = null
        var part: DayPart? = null
        var times: Pair<LocalTime, LocalTime>? = null

        fun take(regex: Regex, block: (MatchResult) -> Boolean) {
            val m = regex.find(text) ?: return
            if (block(m)) text = text.replaceRange(m.range, " ")
        }
        fun day(d: LocalDate) { from = d; to = d }

        take(Regex("""\b(between|from)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\s+(and|to|until|-)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""")) { m ->
            val g = m.groupValues
            val a = hour(g[2], g[3], g[4], g[8])
            val b = hour(g[6], g[7], g[8], g[4])
            if (a != null && b != null && b.isAfter(a)) { times = a to b; true } else false
        }
        take(Regex("""\bday before yesterday\b""")) { day(today.minusDays(2)); true }
        take(Regex("""\blast night\b""")) { day(today.minusDays(1)); part = DayPart.NIGHT; true }
        take(Regex("""\btonight\b""")) { day(today); part = DayPart.NIGHT; true }
        take(Regex("""\bthis (morning|afternoon|evening)\b""")) { m -> day(today); part = DayPart.valueOf(m.groupValues[1].uppercase()); true }
        take(Regex("""\byesterday\b""")) { day(today.minusDays(1)); true }
        take(Regex("""\btoday\b""")) { day(today); true }
        take(Regex("""\b(\d{1,3}) days? ago\b""")) { m -> day(today.minusDays(m.groupValues[1].toLong())); true }
        take(Regex("""\blast week\b""")) {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1)
            from = monday; to = monday.plusDays(DAYS_IN_WEEK - 1); true
        }
        take(Regex("""\bthis week\b""")) {
            from = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); to = today; true
        }
        if (from == null) take(Regex("""\b(last|this|on)?\s*($dayAlt)\b""")) { m ->
            val dow = weekdays.getValue(m.groupValues[2])
            day(
                when (m.groupValues[1]) {
                    "last" -> today.minusDays(1).with(TemporalAdjusters.previousOrSame(dow))
                    "this" -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).with(TemporalAdjusters.nextOrSame(dow))
                    else -> today.with(TemporalAdjusters.previousOrSame(dow))
                },
            )
            true
        }
        if (from == null) take(Regex("""\b(\d{1,2})(?:st|nd|rd|th)?(?: of)?\s+($monthAlt)\b(?:\s+(\d{4}))?""")) { m ->
            date(m.groupValues[1].toInt(), months.getValue(m.groupValues[2]).value, m.groupValues[3].toIntOrNull(), today)?.let { day(it); true } ?: false
        }
        if (from == null) take(Regex("""\b($monthAlt)\s+(\d{1,2})(?:st|nd|rd|th)?\b(?:,?\s+(\d{4}))?""")) { m ->
            date(m.groupValues[2].toInt(), months.getValue(m.groupValues[1]).value, m.groupValues[3].toIntOrNull(), today)?.let { day(it); true } ?: false
        }
        if (from == null) take(Regex("""\b(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?\b""")) { m ->
            val y = m.groupValues[3].toIntOrNull()?.let { if (it < CENTURY) it + MILLENNIUM else it }
            date(m.groupValues[1].toInt(), m.groupValues[2].toInt(), y, today)?.let { day(it); true } ?: false
        }
        if (part == null) take(Regex("""\b(morning|afternoon|evening|night)\b""")) { m -> part = DayPart.valueOf(m.groupValues[1].uppercase()); true }

        val assumptions = mutableListOf<Assumption>()
        if (from == null) {
            day(today)
            if (part == null && times == null) assumptions += Assumption.ASSUMED_TODAY
        }
        val placeHint = Regex("""\b(?:at|in) (?:the )?([a-z][a-z]+(?: [a-z][a-z]+)?)\b""").find(text)?.groupValues?.get(1)
            ?.split(' ')?.filterNot { it in STOP_WORDS }?.joinToString(" ")?.takeIf { it.isNotBlank() }
        val keywords = text.split(Regex("""[^\p{L}\p{N}_]+""")).map { it.trim() }
            .filter { it.length > 1 && it !in STOP_WORDS && it.toIntOrNull() == null }.distinct()

        val span = QuerySpan(from!!, to!!, part.takeIf { times == null }, times?.first, times?.second)
        return ParsedQuery(input.trim(), rangeOf(span), span, keywords, placeHint, assumptions)
    }

    fun withSpan(query: ParsedQuery, span: QuerySpan): ParsedQuery =
        query.copy(span = span, range = rangeOf(span), assumptions = emptyList())

    fun forDay(date: LocalDate): ParsedQuery {
        val span = QuerySpan(date, date)
        return ParsedQuery("", rangeOf(span), span, emptyList(), null, emptyList())
    }

    private fun rangeOf(s: QuerySpan): TimeRange {
        val start: LocalDateTime
        val end: LocalDateTime
        when {
            s.fromTime != null -> { start = s.from.atTime(s.fromTime); end = s.to.atTime(s.toTime) }
            s.part == DayPart.NIGHT -> { start = s.from.atTime(DayPart.NIGHT.startHour, 0); end = s.to.plusDays(1).atTime(DayPart.NIGHT.endHour, 0) }
            s.part != null -> { start = s.from.atTime(s.part.startHour, 0); end = s.to.atTime(s.part.endHour, 0) }
            else -> { start = s.from.atStartOfDay(); end = s.to.plusDays(1).atStartOfDay() }
        }
        return TimeRange(start.atZone(zone).toInstant().toEpochMilli(), end.atZone(zone).toInstant().toEpochMilli())
    }

    // Unqualified dates mean the most recent past occurrence.
    private fun date(day: Int, month: Int, year: Int?, today: LocalDate): LocalDate? = try {
        val d = LocalDate.of(year ?: today.year, month, day)
        if (year == null && d.isAfter(today)) d.minusYears(1) else d
    } catch (_: DateTimeException) {
        null
    }

    private fun hour(h: String, m: String, ampm: String, otherAmpm: String): LocalTime? {
        var hour = h.toIntOrNull() ?: return null
        val minute = m.toIntOrNull() ?: 0
        val marker = ampm.ifEmpty { otherAmpm }
        if (marker == "pm" && hour < NOON) hour += NOON
        if (marker == "am" && hour == NOON) hour = 0
        return if (hour in 0..LAST_HOUR && minute in 0..LAST_MINUTE) LocalTime.of(hour, minute) else null
    }

    private fun normalize(s: String): String = s.lowercase(Locale.ROOT)
        .replace(Regex("""(\d)\s*([ap])\.?m\.?"""), "$1 $2m")
        .replace(Regex("""[?!,;"'()\[\]]"""), " ")
        .replace(Regex("""\.(?!\d)"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    companion object {
        private const val DAYS_IN_WEEK = 7L
        private const val CENTURY = 100
        private const val MILLENNIUM = 2000
        private const val NOON = 12
        private const val LAST_HOUR = 23
        private const val LAST_MINUTE = 59

        val STOP_WORDS = setOf(
            "what", "happened", "happen", "happens", "during", "my", "the", "did", "do", "does", "i", "a", "an", "at", "in", "on",
            "of", "to", "was", "were", "is", "are", "be", "been", "me", "please", "show", "tell", "about", "with", "for", "and",
            "or", "how", "when", "where", "who", "which", "go", "went", "day", "time", "there", "it", "that", "this", "last",
            "can", "you", "could", "would", "whole", "all", "just", "so", "from", "between", "am", "pm", "around", "after",
            "before", "we", "our", "us", "up", "get", "got", "any", "some", "doing", "done", "spend", "spent", "today",
        )
    }
}
