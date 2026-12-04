package app.lifecache.domain.pipeline

import app.lifecache.core.time.FixedClock
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.Place
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.synthetic.SyntheticWorld
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object PlainText : EventText {
    override fun stayAt(place: String?) = if (place != null) "Stay at $place" else "Stay at an unnamed place"
    override fun trip(toPlace: String?) = if (toPlace != null) "Trip to $toPlace" else "Trip"
    override fun photos(count: Int) = if (count == 1) "Photo captured" else "$count photos"
    override fun screenshots(count: Int) = if (count == 1) "Screenshot" else "$count screenshots"
    override fun audio(durationMs: Long) = "Recorded audio (${durationMs / 60_000} min ${durationMs / 1000 % 60} s)"
    override fun openedApp(appLabel: String) = "Opened $appLabel"
    override fun messages(thread: String, count: Int) = "Message in $thread"
    override fun sharedDocument(name: String, thread: String) = "Shared document $name in $thread"
    override fun documentSaved(name: String) = "Document saved: $name"
    override fun directExplanation(signalCount: Int, sources: List<SourceType>) = "$signalCount signals"
    override fun placeHome() = "Home"
    override fun placeCampus() = "Campus"
    override fun placeNumbered(n: Int) = "Place $n"
    override fun timezoneShift(shiftMin: Int, used: List<TimestampSource>, rejected: TimestampSource) =
        "EXIF had no timezone; shifted by ${shiftMin / 60}h${shiftMin % 60}"
    override fun timeConflict(diffMin: Int, used: TimestampSource, rejected: TimestampSource) = "Times differ by $diffMin min"
    override fun outlier(accuracyM: Int, speedKmh: Int) = "Dropped point, accuracy $accuracyM m"
    override fun impossibleTravel(distanceM: Int, minutes: Int, speedKmh: Int) = "$distanceM m in $minutes min"
    override fun planVsObserved(title: String, planned: String, observed: String, percent: Int) =
        "$title was planned at $planned, but you were at $observed for $percent% of it"
    override fun unnamedPlace() = "an unnamed place"
    override fun likelyActivity(title: String) = "Likely: $title"
    override fun likelyStayed(place: String) = "Likely stayed at $place"
    override fun likelyTravel(mode: TravelMode, toPlace: String?, minutes: Int) =
        "Likely ${if (mode == TravelMode.WALK) "walked" else "rode"} to ${toPlace ?: "the next place"}, about $minutes min"
    override fun likelyHomeOvernight() = "Likely at home overnight"
    override fun r1Saw(title: String, planned: String?, observed: String?, percent: Int, evidence: List<String>) =
        listOf("Calendar: $title at $planned", "You were at $observed for $percent%") + evidence
    override fun r2Saw(place: String, gapMin: Int) = listOf("At $place before and after a $gapMin min gap")
    override fun r3Saw(from: String?, to: String?, distanceM: Int, gapMin: Int, mode: TravelMode, expectedMin: Int) =
        listOf("$from to $to, $distanceM m in $gapMin min")
    override fun r4Saw(gapStart: String, gapEnd: String) = listOf("Home at $gapStart and $gapEnd")
    override fun confirmHint(rule: InferenceRule) = "A photo, message or app activity during this time"
}

object Fixtures {
    val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    val today: LocalDate = LocalDate.of(2026, 12, 2)
    val hero: LocalDate = LocalDate.of(2026, 11, 26)
    val clock = FixedClock(LocalDateTime.of(today, LocalTime.of(10, 0)).atZone(zone).toInstant().toEpochMilli(), zone)

    fun at(date: LocalDate, h: Int, m: Int, s: Int = 0): Long =
        LocalDateTime.of(date, LocalTime.of(h, m, s)).atZone(zone).toInstant().toEpochMilli()

    fun toSignals(raw: List<RawSignal>): List<Signal> = raw.mapIndexed { i, r ->
        Signal(
            id = i + 1L, sourceType = r.sourceType, externalId = r.externalId, kind = r.kind, startMs = r.startMs,
            endMs = r.endMs, zoneId = r.zoneId, timeSource = r.timeSource, timeCandidates = r.timeCandidates,
            lat = r.lat, lon = r.lon, accuracyM = r.accuracyM, title = r.title, text = r.text, uri = r.uri,
            metaJson = r.metaJson, provenance = r.provenance, contentHash = r.contentHash, ingestedAtMs = 0L,
        )
    }

    fun demoPlaces(world: SyntheticWorld): List<Place> = world.places.mapIndexed { i, p ->
        Place(i + 1L, p.label, p.lat, p.lon, p.radiusM, 0, LabelSource.USER, Provenance.DEMO)
    }

    fun point(id: Long, ms: Long, lat: Double, lon: Double, acc: Double = 10.0) = Signal(
        id = id, sourceType = SourceType.LOCATION, externalId = "p$id", kind = SignalKind.OBSERVED, startMs = ms,
        endMs = null, zoneId = zone.id, timeSource = TimestampSource.SYSTEM_EVENT,
        timeCandidates = listOf(TimeCandidate(ms, TimestampSource.SYSTEM_EVENT)), lat = lat, lon = lon,
        accuracyM = acc, title = "Location point", text = null, uri = null, metaJson = "{}",
        provenance = Provenance.REAL, contentHash = null, ingestedAtMs = 0L,
    )

    fun signal(
        id: Long,
        type: SourceType,
        ms: Long,
        timeSource: TimestampSource = TimestampSource.SYSTEM_EVENT,
        candidates: List<TimeCandidate> = emptyList(),
        accuracyM: Double? = null,
    ) = Signal(
        id = id, sourceType = type, externalId = "s$id", kind = SignalKind.OBSERVED, startMs = ms, endMs = null,
        zoneId = zone.id, timeSource = timeSource, timeCandidates = candidates, lat = null, lon = null,
        accuracyM = accuracyM, title = "t$id", text = null, uri = null, metaJson = "{}", provenance = Provenance.REAL,
        contentHash = null, ingestedAtMs = 0L,
    )

    const val BASE_LAT = 12.84
    const val BASE_LON = 80.15

    fun north(m: Double) = BASE_LAT + m / 111_320.0
    fun east(m: Double) = BASE_LON + m / (111_320.0 * kotlin.math.cos(Math.toRadians(BASE_LAT)))
}
