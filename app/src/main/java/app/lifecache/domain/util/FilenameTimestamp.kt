package app.lifecache.domain.util

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

/**
 * Parses the capture time that camera and screenshot apps put in file names.
 * Supported: IMG_20261126_102134.jpg, PXL_20261126_102134567.jpg, VID_20261126_102134.mp4,
 * Screenshot_20261126-102134.png, Screenshot_2026-11-26-10-21-34-123_app.png,
 * Screenshot_20261126_102134.png. The name has no zone, so it is read in [zone].
 */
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
