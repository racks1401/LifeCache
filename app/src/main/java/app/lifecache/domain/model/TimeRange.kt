package app.lifecache.domain.model

import java.time.LocalDate
import java.time.ZoneId

data class TimeRange(val startMs: Long, val endMs: Long) {
    init {
        require(endMs >= startMs) { "endMs must be >= startMs" }
    }

    val durationMs: Long get() = endMs - startMs

    operator fun contains(ms: Long): Boolean = ms in startMs until endMs

    fun overlaps(other: TimeRange): Boolean = startMs < other.endMs && other.startMs < endMs

    companion object {
        fun ofDay(date: LocalDate, zone: ZoneId): TimeRange = TimeRange(
            date.atStartOfDay(zone).toInstant().toEpochMilli(),
            date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )

        fun ofDays(lastDay: LocalDate, days: Int, zone: ZoneId): TimeRange = TimeRange(
            lastDay.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli(),
            lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }
}
