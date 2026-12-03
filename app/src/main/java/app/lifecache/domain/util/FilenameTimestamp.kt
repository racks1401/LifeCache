package app.lifecache.domain.util

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

object FilenameTimestamp {
    private val compact = Regex("""^(?:IMG|PXL|VID|Screenshot)[_-](\d{8})[_-](\d{6})""", RegexOption.IGNORE_CASE)
    private val dashed = Regex("""^Screenshot[_-](\d{4})-(\d{2})-(\d{2})-(\d{2})-(\d{2})-(\d{2})""", RegexOption.IGNORE_CASE)

    fun parse(fileName: String, zone: ZoneId): Long? {
        compact.find(fileName)?.let { m ->
            val (d, t) = m.destructured
            return build(d.substring(0, 4), d.substring(4, 6), d.substring(6, 8),
                t.substring(0, 2), t.substring(2, 4), t.substring(4, 6), zone)
        }
        dashed.find(fileName)?.let { m ->
            val (y, mo, d, h, mi, s) = m.destructured
            return build(y, mo, d, h, mi, s, zone)
        }
        return null
    }

    private fun build(y: String, mo: String, d: String, h: String, mi: String, s: String, zone: ZoneId): Long? =
        try {
            LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt())
                .atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        } catch (_: java.time.DateTimeException) {
            null
        }
}
