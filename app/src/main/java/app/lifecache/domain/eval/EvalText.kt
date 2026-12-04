package app.lifecache.domain.eval

import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.pipeline.EventText
import app.lifecache.domain.pipeline.TravelMode

// The benchmark scores times, places and classes, so wording is irrelevant.
internal object EvalText : EventText {
    override fun stayAt(place: String?) = "stay"
    override fun trip(toPlace: String?) = "trip"
    override fun photos(count: Int) = "photo"
    override fun screenshots(count: Int) = "screenshot"
    override fun audio(durationMs: Long) = "audio"
    override fun openedApp(appLabel: String) = "app"
    override fun messages(thread: String, count: Int) = "message"
    override fun sharedDocument(name: String, thread: String) = "shared"
    override fun documentSaved(name: String) = "document"
    override fun directExplanation(signalCount: Int, sources: List<SourceType>) = ""
    override fun placeHome() = "Home"
    override fun placeCampus() = "Campus"
    override fun placeNumbered(n: Int) = "Place $n"
    override fun timezoneShift(shiftMin: Int, used: List<TimestampSource>, rejected: TimestampSource) = ""
    override fun timeConflict(diffMin: Int, used: TimestampSource, rejected: TimestampSource) = ""
    override fun outlier(accuracyM: Int, speedKmh: Int) = ""
    override fun impossibleTravel(distanceM: Int, minutes: Int, speedKmh: Int) = ""
    override fun planVsObserved(title: String, planned: String, observed: String, percent: Int) = ""
    override fun unnamedPlace() = ""
    override fun likelyActivity(title: String) = "likely"
    override fun likelyStayed(place: String) = "likely"
    override fun likelyTravel(mode: TravelMode, toPlace: String?, minutes: Int) = "likely"
    override fun likelyHomeOvernight() = "likely"
    override fun r1Saw(title: String, planned: String?, observed: String?, percent: Int, evidence: List<String>) = emptyList<String>()
    override fun r2Saw(place: String, gapMin: Int) = emptyList<String>()
    override fun r3Saw(from: String?, to: String?, distanceM: Int, gapMin: Int, mode: TravelMode, expectedMin: Int) = emptyList<String>()
    override fun r4Saw(gapStart: String, gapEnd: String) = emptyList<String>()
    override fun confirmHint(rule: InferenceRule) = ""
}
