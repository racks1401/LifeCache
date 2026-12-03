package app.lifecache.data.source

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import app.lifecache.core.time.Clock
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.Meta
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject

/** Calendar instances in the range. These are plans (PLANNED), not observations. */
class CalendarSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) : SignalSource {
    override val type = SourceType.CALENDAR
    override val requiredPermissions = listOf(Manifest.permission.READ_CALENDAR)

    override suspend fun availability(): SourceAvailability =
        if (MediaPermissions.granted(context, Manifest.permission.READ_CALENDAR)) SourceAvailability.GRANTED
        else SourceAvailability.DENIED

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        if (availability() != SourceAvailability.GRANTED) return@withContext emptyList()
        val zone = clock.zone()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, range.startMs)
            ContentUris.appendId(it, range.endMs)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.ALL_DAY,
        )
        val out = mutableListOf<RawSignal>()
        context.contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext()) {
                val eventId = c.getLong(0)
                val begin = c.getLong(1)
                val end = c.getLong(2)
                val location = c.getString(4).orEmpty()
                out += RawSignal(
                    sourceType = type, externalId = "cal:$eventId:$begin", kind = SignalKind.PLANNED,
                    startMs = begin, endMs = end, zoneId = zone.id, timeSource = TimestampSource.CALENDAR_SCHEDULE,
                    timeCandidates = listOf(TimeCandidate(begin, TimestampSource.CALENDAR_SCHEDULE, "begin")),
                    title = c.getString(3).orEmpty(), text = location.ifEmpty { null },
                    metaJson = Meta.of(
                        "location" to location, "calendar" to c.getString(5).orEmpty(),
                        "allDay" to (c.getInt(6) == 1), "attendees" to attendeeCount(eventId),
                    ),
                    provenance = Provenance.REAL,
                )
            }
        }
        out
    }

    /** Count only; attendee names are never read. */
    private fun attendeeCount(eventId: Long): Int = context.contentResolver.query(
        CalendarContract.Attendees.CONTENT_URI, arrayOf(CalendarContract.Attendees._ID),
        "${CalendarContract.Attendees.EVENT_ID} = ?", arrayOf(eventId.toString()), null,
    )?.use { it.count } ?: 0
}
