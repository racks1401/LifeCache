package app.lifecache.domain.importer

import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.pipeline.OutlierFilter
import app.lifecache.domain.util.Meta
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.Reader
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlin.math.roundToLong

class UnknownFormatException : Exception("unknown file format")

data class ParseStats(val recognized: Int, val emitted: Int)

class LocationHistoryParser(private val zone: ZoneId) {
    private var recognized = 0
    private var emitted = 0
    private lateinit var sink: (RawSignal) -> Unit

    // Records.json, the newer on-device Timeline export, its iOS array variant and Semantic Location History.
    fun parse(reader: Reader, onSignal: (RawSignal) -> Unit): ParseStats {
        sink = onSignal
        recognized = 0
        emitted = 0
        val json = JsonStream(reader)
        try {
            when (json.peekChar()) {
                '[' -> streamArray(json) { segment(it) }
                '{' -> if (json.beginObjectBody()) {
                    do {
                        when (json.readName()) {
                            "locations" -> streamArray(json) { record(it) }
                            "semanticSegments" -> streamArray(json) { segment(it) }
                            "rawSignals" -> streamArray(json) { rawSignal(it) }
                            "timelineObjects" -> streamArray(json) { timelineObject(it) }
                            else -> json.skipValue()
                        }
                    } while (json.hasNext('}'))
                }
                else -> throw UnknownFormatException()
            }
        } catch (_: MalformedJsonException) {
            throw UnknownFormatException()
        }
        if (recognized == 0) throw UnknownFormatException()
        return ParseStats(recognized, emitted)
    }

    private fun streamArray(json: JsonStream, each: (JsonObject) -> Unit) {
        if (json.peekChar() != '[') { json.skipValue(); return }
        if (!json.beginArrayBody()) return
        do {
            (json.readValue() as? JsonObject)?.let(each)
        } while (json.hasNext(']'))
    }

    private fun record(o: JsonObject) {
        val lat = o.num("latitudeE7")?.div(E7) ?: return
        val lon = o.num("longitudeE7")?.div(E7) ?: return
        val ms = o.str("timestamp")?.let(::time) ?: o["timestampMs"]?.let { (it as? JsonPrimitive)?.contentOrNull?.toLongOrNull() } ?: return
        recognized++
        point(ms, lat, lon, o.num("accuracy"), "records")
    }

    private fun segment(o: JsonObject) {
        val start = o.str("startTime")?.let(::time)
        val end = o.str("endTime")?.let(::time)
        (o["timelinePath"] as? JsonArray)?.let { path ->
            recognized++
            path.mapNotNull { it as? JsonObject }.forEach { p ->
                val (lat, lon) = p.str("point")?.let(::latLng) ?: return@forEach
                val ms = p.str("time")?.let(::time)
                    ?: p.str("durationMinutesOffsetFromStartTime")?.toDoubleOrNull()?.let { off -> start?.plus((off * MS_PER_MIN).roundToLong()) }
                    ?: return@forEach
                point(ms, lat, lon, null, "path")
            }
        }
        (o["visit"] as? JsonObject)?.let { visit ->
            val top = visit["topCandidate"] as? JsonObject ?: return@let
            val loc = top["placeLocation"]
            val ll = when (loc) {
                is JsonObject -> loc.str("latLng")?.let(::latLng)
                is JsonPrimitive -> loc.contentOrNull?.let(::latLng)
                else -> null
            } ?: return@let
            if (start == null || end == null || end <= start) return@let
            recognized++
            visit(start, end, ll.first, ll.second, top.str("semanticType"))
        }
        (o["activity"] as? JsonObject)?.let { act ->
            if (start == null || end == null) return@let
            recognized++
            endpoint(act["start"])?.let { point(start, it.first, it.second, null, "activity") }
            endpoint(act["end"])?.let { point(end, it.first, it.second, null, "activity") }
        }
    }

    private fun rawSignal(o: JsonObject) {
        val pos = o["position"] as? JsonObject ?: return
        val (lat, lon) = (pos.str("LatLng") ?: pos.str("latLng"))?.let(::latLng) ?: return
        val ms = pos.str("timestamp")?.let(::time) ?: return
        recognized++
        point(ms, lat, lon, pos.num("accuracyMeters"), "raw")
    }

    private fun timelineObject(o: JsonObject) {
        (o["placeVisit"] as? JsonObject)?.let { v ->
            val loc = v["location"] as? JsonObject ?: return@let
            val dur = v["duration"] as? JsonObject ?: return@let
            val lat = loc.num("latitudeE7")?.div(E7) ?: return@let
            val lon = loc.num("longitudeE7")?.div(E7) ?: return@let
            val start = dur.str("startTimestamp")?.let(::time) ?: return@let
            val end = dur.str("endTimestamp")?.let(::time) ?: return@let
            if (end <= start) return@let
            recognized++
            visit(start, end, lat, lon, loc.str("semanticType"))
        }
        (o["activitySegment"] as? JsonObject)?.let { a ->
            val dur = a["duration"] as? JsonObject ?: return@let
            val start = dur.str("startTimestamp")?.let(::time) ?: return@let
            val end = dur.str("endTimestamp")?.let(::time) ?: return@let
            recognized++
            e7(a["startLocation"])?.let { point(start, it.first, it.second, null, "activity") }
            e7(a["endLocation"])?.let { point(end, it.first, it.second, null, "activity") }
        }
    }

    private fun endpoint(e: JsonElement?): Pair<Double, Double>? = when (e) {
        is JsonPrimitive -> e.contentOrNull?.let(::latLng)
        is JsonObject -> e.str("latLng")?.let(::latLng)
        else -> null
    }

    private fun e7(e: JsonElement?): Pair<Double, Double>? {
        val o = e as? JsonObject ?: return null
        return (o.num("latitudeE7")?.div(E7) ?: return null) to (o.num("longitudeE7")?.div(E7) ?: return null)
    }

    private fun point(ms: Long, lat: Double, lon: Double, accuracy: Double?, kind: String) {
        if (!valid(lat, lon)) return
        emitted++
        sink(
            RawSignal(
                sourceType = SourceType.LOCATION, externalId = "imp:loc:$ms:${key(lat)}:${key(lon)}",
                kind = SignalKind.OBSERVED, startMs = ms, zoneId = zone.id, timeSource = TimestampSource.SYSTEM_EVENT,
                timeCandidates = listOf(TimeCandidate(ms, TimestampSource.SYSTEM_EVENT, "export")),
                lat = lat, lon = lon, accuracyM = accuracy, title = POINT_TITLE,
                metaJson = Meta.of("source" to kind), provenance = Provenance.IMPORTED,
            ),
        )
    }

    private fun visit(start: Long, end: Long, lat: Double, lon: Double, placeType: String?) {
        if (!valid(lat, lon)) return
        emitted++
        sink(
            RawSignal(
                sourceType = SourceType.LOCATION, externalId = "imp:visit:$start:$end:${key(lat)}:${key(lon)}",
                kind = SignalKind.OBSERVED, startMs = start, endMs = end, zoneId = zone.id,
                timeSource = TimestampSource.SYSTEM_EVENT,
                timeCandidates = listOf(TimeCandidate(start, TimestampSource.SYSTEM_EVENT, "export")),
                lat = lat, lon = lon, title = VISIT_TITLE,
                metaJson = Meta.of(OutlierFilter.SEGMENT_KEY to OutlierFilter.SEGMENT_VISIT, "placeType" to placeType),
                provenance = Provenance.IMPORTED,
            ),
        )
    }

    private fun valid(lat: Double, lon: Double) = lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)

    private fun key(v: Double) = (v * E5).roundToLong()

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.longOrNull?.toDouble() }

    companion object {
        private const val E7 = 1e7
        private const val E5 = 1e5
        private const val MS_PER_MIN = 60_000.0
        const val POINT_TITLE = "Location point"
        const val VISIT_TITLE = "Visit"
        private val number = Regex("""-?\d+(?:\.\d+)?""")

        fun latLng(text: String): Pair<Double, Double>? {
            val nums = number.findAll(text).map { it.value.toDouble() }.take(2).toList()
            return if (nums.size == 2) nums[0] to nums[1] else null
        }

        fun time(text: String): Long? = try {
            OffsetDateTime.parse(text).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            try { Instant.parse(text).toEpochMilli() } catch (_: DateTimeParseException) { null }
        }
    }
}
