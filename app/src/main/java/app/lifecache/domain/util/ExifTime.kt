package app.lifecache.domain.util

import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object ExifTime {
    private val format = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    // Without an offset the wall-clock time is read in the device zone.
    fun parse(dateTimeOriginal: String?, offsetTimeOriginal: String?, deviceZone: ZoneId): TimeCandidate? {
        if (dateTimeOriginal.isNullOrBlank()) return null
        val local = try {
            LocalDateTime.parse(dateTimeOriginal.trim(), format)
        } catch (_: DateTimeException) {
            return null
        }
        val offset = offsetTimeOriginal?.trim()?.takeIf { it.isNotEmpty() }?.let {
            try {
                ZoneOffset.of(it)
            } catch (_: DateTimeException) {
                null
            }
        }
        return if (offset != null) {
            TimeCandidate(local.toInstant(offset).toEpochMilli(), TimestampSource.EXIF_OFFSET, "exif")
        } else {
            TimeCandidate(local.atZone(deviceZone).toInstant().toEpochMilli(), TimestampSource.EXIF_NO_OFFSET, "exif")
        }
    }
}
