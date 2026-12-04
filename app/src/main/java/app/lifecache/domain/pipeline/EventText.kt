package app.lifecache.domain.pipeline

import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource

// Wording lives in strings.xml; the app passes an implementation backed by resources.
interface EventText {
    fun stayAt(place: String?): String
    fun trip(toPlace: String?): String
    fun photos(count: Int): String
    fun screenshots(count: Int): String
    fun audio(durationMs: Long): String
    fun openedApp(appLabel: String): String
    fun messages(thread: String, count: Int): String
    fun sharedDocument(name: String, thread: String): String
    fun documentSaved(name: String): String
    fun directExplanation(signalCount: Int, sources: List<SourceType>): String
    fun placeHome(): String
    fun placeCampus(): String
    fun placeNumbered(n: Int): String
    fun timezoneShift(shiftMin: Int, used: List<TimestampSource>, rejected: TimestampSource): String
    fun timeConflict(diffMin: Int, used: TimestampSource, rejected: TimestampSource): String
    fun outlier(accuracyM: Int, speedKmh: Int): String
    fun impossibleTravel(distanceM: Int, minutes: Int, speedKmh: Int): String
}
