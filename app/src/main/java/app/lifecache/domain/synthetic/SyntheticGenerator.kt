package app.lifecache.domain.synthetic

import app.lifecache.core.time.Clock
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.ContentHash
import app.lifecache.domain.util.Meta
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Builds a deterministic demo week with ground truth: days from (last Thursday - 3)
 * to today. Same seed, clock and zone always give the same world.
 * All names are fictional and coordinates are synthetic offsets from a base point.
 */
class SyntheticGenerator(
    private val seed: Long,
    private val clock: Clock,
    private val zone: ZoneId,
    private val config: SyntheticConfig = SyntheticConfig(),
) {
    private val geo = Geo(config.baseLat, config.baseLon)

    private data class Spot(val label: String, val northM: Double, val eastM: Double)

    private val hostel = Spot(HOSTEL, 0.0, 0.0)
    private val seminarHall = Spot(SEMINAR_HALL, 700.0, 500.0)
    private val canteen = Spot(CANTEEN, 500.0, 800.0)
    private val library = Spot(LIBRARY, 850.0, 1000.0)
    private val spots = listOf(hostel, seminarHall, canteen, library)

    fun generate(): SyntheticWorld {
        val random = Random(seed)
        val nowMs = clock.nowMs()
        val today = clock.now().atZone(zone).toLocalDate()
        val hero = lastThursday(today)
        val first = hero.minusDays(3)
        val days = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()

        val signals = mutableListOf<RawSignal>()
        val truth = mutableListOf<TruthEvent>()
        for (date in days) {
            val day = DayWriter(date, random)
            when {
                date == hero -> day.heroDay()
                date == hero.minusDays(1) -> day.studyDay()
                date.dayOfWeek == DayOfWeek.FRIDAY -> day.sparseDay()
                date.dayOfWeek == DayOfWeek.SATURDAY -> day.homeDay()
                date.dayOfWeek == DayOfWeek.SUNDAY -> Unit
                else -> day.classDay()
            }
            signals += day.signals
            truth += day.truth
        }

        // Today is partial: nothing after "now".
        val visible = signals.filter { it.startMs <= nowMs }.map { s ->
            if (s.endMs != null && s.endMs > nowMs) s.copy(endMs = nowMs) else s
        }
        val visibleTruth = truth.filter { it.startMs <= nowMs }.map { it.copy(endMs = minOf(it.endMs, nowMs)) }

        return SyntheticWorld(
            signals = applyNoise(visible, Random(seed xor NOISE_SALT)).sortedWith(compareBy({ it.startMs }, { it.externalId })),
            places = spots.map { DemoPlace(it.label, geo.lat(it.northM), geo.lon(it.eastM), PLACE_RADIUS_M) },
            truthEvents = visibleTruth.sortedBy { it.startMs },
            days = days,
            heroDay = hero,
        )
    }

    private fun applyNoise(signals: List<RawSignal>, random: Random): List<RawSignal> {
        if (config.dropRate <= 0.0 && config.timeJitterSec <= 0 && config.locationNoiseM <= 0.0) return signals
        return signals.mapNotNull { s ->
            if (config.dropRate > 0.0 && random.nextDouble() < config.dropRate) return@mapNotNull null
            var out = s
            if (config.timeJitterSec > 0) {
                val shift = random.nextLong(-config.timeJitterSec.toLong(), config.timeJitterSec.toLong() + 1) * MS_PER_SEC
                out = out.copy(startMs = out.startMs + shift, endMs = out.endMs?.plus(shift))
            }
            if (config.locationNoiseM > 0.0 && out.lat != null && out.lon != null) {
                val r = random.nextDouble() * config.locationNoiseM
                val a = random.nextDouble() * 2 * Math.PI
                out = out.copy(
                    lat = out.lat + r * cos(a) / Geo.METERS_PER_DEG_LAT,
                    lon = out.lon + (geo.lon(r * sin(a)) - config.baseLon),
                )
            }
            out
        }
    }

    /** Writes one day of signals and truth. */
    private inner class DayWriter(private val date: LocalDate, private val random: Random) {
        val signals = mutableListOf<RawSignal>()
        val truth = mutableListOf<TruthEvent>()
        private var counter = 0
        private val dayTag = date.format(DateTimeFormatter.BASIC_ISO_DATE)

        fun at(h: Int, m: Int, s: Int = 0): Long =
            date.atTime(h % HOURS_PER_DAY, m, s).atZone(zone).toInstant().toEpochMilli() +
                if (h == HOURS_PER_DAY) dayMs() else 0L

        private fun dayMs() = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() -
            date.atStartOfDay(zone).toInstant().toEpochMilli()

        private fun id(type: SourceType) = "demo-$dayTag-${type.name.lowercase()}-${counter++}"

        private fun minutes(n: Int) = n * MS_PER_MIN

        // ---- Location ----

        fun stay(spot: Spot, fromMs: Long, toMs: Long, stepMin: Int, truthLabel: String? = spot.label, endInclusive: Boolean = true) {
            var t = fromMs
            while (t < toMs) {
                point(spot.northM, spot.eastM, t)
                t += minutes(stepMin)
            }
            if (endInclusive) point(spot.northM, spot.eastM, toMs)
            if (truthLabel != null) truth += TruthEvent(fromMs, toMs, spot.label, truthLabel, hiddenFromSignals = false)
        }

        fun trip(a: Spot, b: Spot, fromMs: Long, toMs: Long, stepMin: Int) {
            var t = fromMs + minutes(stepMin)
            while (t < toMs) {
                val f = (t - fromMs).toDouble() / (toMs - fromMs)
                point(a.northM + (b.northM - a.northM) * f, a.eastM + (b.eastM - a.eastM) * f, t)
                t += minutes(stepMin)
            }
            truth += TruthEvent(fromMs, toMs, null, "Trip to ${b.label}", hiddenFromSignals = false)
        }

        fun point(northM: Double, eastM: Double, ms: Long, accuracyM: Double? = null) {
            val r = random.nextDouble() * config.pointScatterM
            val a = random.nextDouble() * 2 * Math.PI
            val acc = accuracyM ?: (MIN_ACCURACY_M + random.nextDouble() * ACCURACY_SPREAD_M)
            signals += RawSignal(
                sourceType = SourceType.LOCATION, externalId = id(SourceType.LOCATION), kind = SignalKind.OBSERVED,
                startMs = ms, zoneId = zone.id, timeSource = TimestampSource.SYSTEM_EVENT,
                timeCandidates = listOf(TimeCandidate(ms, TimestampSource.SYSTEM_EVENT, "fix")),
                lat = geo.lat(northM + r * cos(a)), lon = geo.lon(eastM + r * sin(a)), accuracyM = acc,
                title = "Location point", metaJson = Meta.of("provider" to "demo"), provenance = Provenance.DEMO,
            )
        }

        // ---- Other sources ----

        fun photo(ms: Long, spot: Spot?, exifSkewMin: Int = 0) {
            val name = "IMG_${fileStamp(ms)}.jpg"
            val exif = if (exifSkewMin == 0) {
                TimeCandidate(ms, TimestampSource.EXIF_OFFSET, "exif")
            } else {
                TimeCandidate(ms - minutes(exifSkewMin), TimestampSource.EXIF_NO_OFFSET, "exif")
            }
            val ext = id(SourceType.PHOTO)
            signals += RawSignal(
                sourceType = SourceType.PHOTO, externalId = ext, kind = SignalKind.OBSERVED, startMs = ms,
                zoneId = zone.id, timeSource = TimestampSource.MEDIASTORE_TAKEN,
                timeCandidates = listOf(
                    TimeCandidate(ms, TimestampSource.MEDIASTORE_TAKEN, "date_taken"),
                    TimeCandidate(ms, TimestampSource.FILENAME, "filename"),
                    exif,
                    TimeCandidate(ms + minutes(1), TimestampSource.FILE_MTIME, "date_added"),
                ),
                lat = spot?.let { geo.lat(it.northM) }, lon = spot?.let { geo.lon(it.eastM) },
                accuracyM = spot?.let { PHOTO_GPS_ACCURACY_M },
                title = name, uri = "demo://photo/$ext",
                metaJson = Meta.of("bucket" to "Camera", "displayName" to name, "size" to PHOTO_SIZE),
                provenance = Provenance.DEMO, contentHash = ContentHash.ofText(ext),
            )
        }

        fun screenshot(ms: Long, ocr: String, hashKey: String) {
            val name = "Screenshot_${fileStamp(ms).replace('_', '-')}.png"
            val ext = id(SourceType.SCREENSHOT)
            signals += RawSignal(
                sourceType = SourceType.SCREENSHOT, externalId = ext, kind = SignalKind.OBSERVED, startMs = ms,
                zoneId = zone.id, timeSource = TimestampSource.MEDIASTORE_TAKEN,
                timeCandidates = listOf(
                    TimeCandidate(ms, TimestampSource.MEDIASTORE_TAKEN, "date_taken"),
                    TimeCandidate(ms, TimestampSource.FILENAME, "filename"),
                    TimeCandidate(ms, TimestampSource.FILE_MTIME, "date_added"),
                ),
                title = name, text = ocr, uri = "demo://screenshot/$ext",
                metaJson = Meta.of("bucket" to "Screenshots", "displayName" to name, "size" to SCREENSHOT_SIZE),
                provenance = Provenance.DEMO, contentHash = ContentHash.ofText(hashKey),
            )
        }

        fun voice(startMs: Long, durationMs: Long) {
            val mtime = startMs + durationMs
            val name = "Recording_${fileStamp(startMs)}.m4a"
            signals += RawSignal(
                sourceType = SourceType.VOICE_NOTE, externalId = id(SourceType.VOICE_NOTE), kind = SignalKind.OBSERVED,
                startMs = startMs, endMs = mtime, zoneId = zone.id, timeSource = TimestampSource.FILE_MTIME,
                timeCandidates = listOf(TimeCandidate(mtime, TimestampSource.FILE_MTIME, "date_modified")),
                title = name,
                metaJson = Meta.of("durationMs" to durationMs, "folder" to "Recordings"),
                provenance = Provenance.DEMO,
            )
        }

        fun document(ms: Long, name: String, folder: String, mime: String) {
            signals += RawSignal(
                sourceType = SourceType.DOCUMENT, externalId = id(SourceType.DOCUMENT), kind = SignalKind.OBSERVED,
                startMs = ms, zoneId = zone.id, timeSource = TimestampSource.FILE_MTIME,
                timeCandidates = listOf(TimeCandidate(ms, TimestampSource.FILE_MTIME, "last_modified")),
                title = name, text = name,
                metaJson = Meta.of("folder" to folder, "mime" to mime), provenance = Provenance.DEMO,
            )
        }

        fun app(startMs: Long, endMs: Long, label: String, pkg: String, category: String) {
            signals += RawSignal(
                sourceType = SourceType.APP_ACTIVITY, externalId = id(SourceType.APP_ACTIVITY), kind = SignalKind.OBSERVED,
                startMs = startMs, endMs = endMs, zoneId = zone.id, timeSource = TimestampSource.SYSTEM_EVENT,
                timeCandidates = listOf(TimeCandidate(startMs, TimestampSource.SYSTEM_EVENT, "resumed")),
                title = label, metaJson = Meta.of("package" to pkg, "category" to category), provenance = Provenance.DEMO,
            )
        }

        fun message(ms: Long, thread: String, snippet: String, attachment: String? = null) {
            signals += RawSignal(
                sourceType = SourceType.MESSAGE, externalId = id(SourceType.MESSAGE), kind = SignalKind.OBSERVED,
                startMs = ms, zoneId = zone.id, timeSource = TimestampSource.SYSTEM_EVENT,
                timeCandidates = listOf(TimeCandidate(ms, TimestampSource.SYSTEM_EVENT, "sent")),
                title = thread, text = snippet.take(MAX_SNIPPET),
                metaJson = Meta.of("thread" to thread, "attachment" to attachment, "direction" to "out"),
                provenance = Provenance.DEMO,
            )
        }

        fun calendar(startMs: Long, endMs: Long, title: String, location: String, attendees: Int) {
            signals += RawSignal(
                sourceType = SourceType.CALENDAR, externalId = id(SourceType.CALENDAR), kind = SignalKind.PLANNED,
                startMs = startMs, endMs = endMs, zoneId = zone.id, timeSource = TimestampSource.CALENDAR_SCHEDULE,
                timeCandidates = listOf(TimeCandidate(startMs, TimestampSource.CALENDAR_SCHEDULE, "begin")),
                title = title, text = location,
                metaJson = Meta.of("location" to location, "calendar" to "Classes", "allDay" to false, "attendees" to attendees),
                provenance = Provenance.DEMO,
            )
        }

        private fun fileStamp(ms: Long): String =
            java.time.Instant.ofEpochMilli(ms).atZone(zone).format(FILE_STAMP)

        private fun jitterMin(maxMin: Int) = random.nextInt(-maxMin, maxMin + 1)

        // ---- Day patterns ----

        /** Last Thursday. Matches the golden table in CLAUDE.md section 8. */
        fun heroDay() {
            stay(hostel, at(0, 0), at(8, 41), stepMin = 10)
            trip(hostel, seminarHall, at(8, 41), at(9, 12), stepMin = 5)
            stay(seminarHall, at(9, 12), at(11, 15), stepMin = 5)
            point(OUTLIER_NORTH_M, OUTLIER_EAST_M, at(10, 10), accuracyM = OUTLIER_ACCURACY_M)
            truth += TruthEvent(at(10, 0), at(10, 30), SEMINAR_HALL, "Project Presentation", hiddenFromSignals = true)

            document(at(9, 31), "Presentation_final.pdf", "Downloads", "application/pdf")
            app(at(9, 40), at(10, 2), "Slides", "com.example.slides", "PRESENTATION")
            screenshot(at(9, 44), "Project Presentation - Final Review", hashKey = "hero-slide")
            screenshot(at(9, 44, 10), "Project Presentation - Final Review", hashKey = "hero-slide")
            voice(at(10, 3), VOICE_HERO_MS)
            photo(at(10, 21, 34), seminarHall, exifSkewMin = config.heroExifSkewMin)
            app(at(10, 44), at(10, 47), "Chat", "com.example.chat", "MESSAGING")
            message(at(10, 45), "Project Group", "Presentation_final.pdf (file attached)", attachment = "Presentation_final.pdf")
            calendar(at(10, 0), at(10, 30), "Project Presentation", SEMINAR_HALL, attendees = 6)
            calendar(at(11, 0), at(11, 30), "Team sync", LIBRARY, attendees = 4)

            trip(seminarHall, canteen, at(11, 15), at(11, 30), stepMin = 5)
            stay(canteen, at(11, 30), at(11, 52), stepMin = 5)
            truth += TruthEvent(at(11, 52), at(12, 0), null, "Walk to Library", hiddenFromSignals = true)
            photo(at(12, 0), library)
            truth += TruthEvent(at(12, 0), at(12, 1), LIBRARY, "Photo at Library", hiddenFromSignals = false)
            stay(hostel, at(17, 20), at(23, 50), stepMin = 10)
        }

        /** The day before the hero day: two Library photos 50 min apart, nothing in between (rule R2). */
        fun studyDay() {
            stay(hostel, at(0, 0), at(9, 30), stepMin = 10)
            app(at(9, 0), at(9, 20), "Browser", "com.example.browser", "BROWSER")
            photo(at(14, 0), library)
            photo(at(14, 50), library)
            truth += TruthEvent(at(14, 0), at(14, 50), LIBRARY, "Stayed at Library", hiddenFromSignals = true)
            stay(hostel, at(18, 0), at(23, 50), stepMin = 10)
            document(at(20, 30), "Study_notes.docx", "Documents", DOCX_MIME)
            message(at(21, 5), "Project Group", "Slides look good, see you tomorrow")
        }

        /** Normal class day with a little seeded variation. */
        fun classDay() {
            val leave = at(8, 30) + minutes(jitterMin(CLASS_JITTER_MIN))
            stay(hostel, at(0, 0), leave, stepMin = 10)
            trip(hostel, seminarHall, leave, at(9, 0), stepMin = 5)
            stay(seminarHall, at(9, 0), at(12, 30), stepMin = 5)
            trip(seminarHall, canteen, at(12, 30), at(12, 40), stepMin = 5)
            stay(canteen, at(12, 40), at(13, 20), stepMin = 5)
            trip(canteen, seminarHall, at(13, 20), at(13, 30), stepMin = 5)
            stay(seminarHall, at(13, 30), at(16, 0), stepMin = 5)
            trip(seminarHall, hostel, at(16, 0), at(16, 30), stepMin = 5)
            stay(hostel, at(16, 30), at(23, 50), stepMin = 10)

            calendar(at(9, 0), at(10, 0), "Lecture: Data Structures", SEMINAR_HALL, attendees = 40)
            calendar(at(13, 30), at(15, 30), "Lab session", SEMINAR_HALL, attendees = 20)
            app(at(9, 10), at(9, 40) + minutes(jitterMin(CLASS_JITTER_MIN)), "Notes", "com.example.notes", "NOTES")
            photo(at(11, 5) + minutes(jitterMin(CLASS_JITTER_MIN)), seminarHall)
            screenshot(at(14, 20), "Lab exercise 3 - linked lists", hashKey = "lab-$dayTag")
            document(at(15, 45), "Lab_report.docx", "Documents", DOCX_MIME)
            message(at(18, 30), "Hostel friends", "Dinner at 8?")
            app(at(20, 0), at(20, 30), "Browser", "com.example.browser", "BROWSER")
            if (date.dayOfWeek == DayOfWeek.MONDAY) voice(at(10, 15), VOICE_SHORT_MS)
        }

        /** Friday: two signals only. */
        fun sparseDay() {
            photo(at(13, 10), null)
            message(at(19, 40), "Family", "Reached safely")
        }

        /** Saturday: at the hostel all day with a few messages. */
        fun homeDay() {
            stay(hostel, at(0, 0), at(23, 50), stepMin = 15)
            message(at(11, 20), "Hostel friends", "Anyone up for cricket?")
            message(at(15, 5), "Family", "Will call in the evening")
            message(at(21, 40), "Project Group", "Monday meeting at 10")
            app(at(16, 0), at(16, 40), "Browser", "com.example.browser", "BROWSER")
        }
    }

    companion object {
        const val HOSTEL = "Hostel"
        const val SEMINAR_HALL = "Seminar Hall"
        const val CANTEEN = "Canteen"
        const val LIBRARY = "Library"

        private const val PLACE_RADIUS_M = 80.0
        private const val OUTLIER_NORTH_M = 12_000.0
        private const val OUTLIER_EAST_M = 500.0
        private const val OUTLIER_ACCURACY_M = 1_800.0
        private const val MIN_ACCURACY_M = 8.0
        private const val ACCURACY_SPREAD_M = 17.0
        private const val PHOTO_GPS_ACCURACY_M = 10.0
        private const val PHOTO_SIZE = 2_400_000
        private const val SCREENSHOT_SIZE = 380_000
        private const val VOICE_HERO_MS = (4 * 60 + 12) * 1000L
        private const val VOICE_SHORT_MS = 2 * 60 * 1000L
        private const val CLASS_JITTER_MIN = 3
        private const val MAX_SNIPPET = 80
        private const val HOURS_PER_DAY = 24
        private const val MS_PER_SEC = 1000L
        private const val MS_PER_MIN = 60_000L
        private const val NOISE_SALT = 0x5EEDL
        private const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        private val FILE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

        /** Most recent Thursday strictly before [today]. */
        fun lastThursday(today: LocalDate): LocalDate =
            today.minusDays(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.THURSDAY))
    }
}
