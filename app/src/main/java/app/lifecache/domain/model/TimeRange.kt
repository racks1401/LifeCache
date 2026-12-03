package app.lifecache.domain.model

import java.time.LocalDate
import java.time.ZoneId

/** Half-open time interval [startMs, endMs) in epoch millis. */
data class TimeRange(val startMs: Long, val endMs: Long) {
    init {
        require(endMs >= startMs) { "endMs must be >= startMs" }
    }

    val durationMs: Long get() = endMs - startMs

    operator fun contains(ms: Long): Boolean = ms in startMs until endMs

    fun overlaps(other: TimeRange): Boolean = startMs < other.endMs && other.startMs < endMs

    companion object {
        /** The whole local day [00:00, next day 00:00) in [zone]. DST-safe. */
        fun ofDay(date: LocalDate, zone: ZoneId): TimeRange = TimeRange(
            date.atStartOfDay(zone).toInstant().toEpochMilli(),
            date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )

        /** [days] whole local days ending with (and including) [lastDay]. */
        fun ofDays(lastDay: LocalDate, days: Int, zone: ZoneId): TimeRange = TimeRange(
            lastDay.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli(),
            lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }
}
