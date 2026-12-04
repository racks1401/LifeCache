package app.lifecache.data.repo

import android.content.Context
import app.lifecache.R
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.pipeline.EventText
import app.lifecache.domain.pipeline.TravelMode
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.abs

class ResourceEventText @Inject constructor(@ApplicationContext private val context: Context) : EventText {
    private val res get() = context.resources

    override fun stayAt(place: String?) =
        if (place != null) context.getString(R.string.ev_stay_at, place) else context.getString(R.string.ev_stay_unnamed)

    override fun trip(toPlace: String?) =
        if (toPlace != null) context.getString(R.string.ev_trip_to, toPlace) else context.getString(R.string.ev_trip)

    override fun photos(count: Int) = res.getQuantityString(R.plurals.ev_photos, count, count)

    override fun screenshots(count: Int) = res.getQuantityString(R.plurals.ev_screenshots, count, count)

    override fun audio(durationMs: Long): String {
        val total = (durationMs / MS_PER_SEC).toInt()
        val min = total / SEC_PER_MIN
        return if (min > 0) context.getString(R.string.ev_audio_min_sec, min, total % SEC_PER_MIN)
        else context.getString(R.string.ev_audio_sec, total)
    }

    override fun openedApp(appLabel: String) = context.getString(R.string.ev_opened_app, appLabel)

    override fun messages(thread: String, count: Int) = res.getQuantityString(R.plurals.ev_messages, count, count, thread)

    override fun sharedDocument(name: String, thread: String) = context.getString(R.string.ev_shared_document, name, thread)

    override fun documentSaved(name: String) = context.getString(R.string.ev_document_saved, name)

    override fun directExplanation(signalCount: Int, sources: List<SourceType>): String {
        val names = sources.joinToString(context.getString(R.string.list_separator)) { context.getString(it.labelRes()) }
        return res.getQuantityString(R.plurals.ev_direct_explanation, signalCount, signalCount, names)
    }

    override fun placeHome() = context.getString(R.string.place_home)
    override fun placeCampus() = context.getString(R.string.place_campus)
    override fun placeNumbered(n: Int) = context.getString(R.string.place_numbered, n)

    override fun timezoneShift(shiftMin: Int, used: List<TimestampSource>, rejected: TimestampSource): String {
        val sign = if (shiftMin < 0) "-" else "+"
        val h = abs(shiftMin) / SEC_PER_MIN
        val m = abs(shiftMin) % SEC_PER_MIN
        val shift = if (m == 0) context.getString(R.string.shift_h, sign, h) else context.getString(R.string.shift_hm, sign, h, m)
        val others = used.filter { it != rejected }.map { context.getString(it.labelRes()) }
        val usedText = when (others.size) {
            0 -> ""
            1 -> others.single()
            else -> context.getString(R.string.ts_and, others.dropLast(1).joinToString(context.getString(R.string.list_separator)), others.last())
        }
        return context.getString(R.string.note_zone_shift, context.getString(rejected.labelRes()), shift, usedText)
    }

    override fun timeConflict(diffMin: Int, used: TimestampSource, rejected: TimestampSource) =
        context.getString(R.string.note_time_conflict, context.getString(rejected.labelRes()), diffMin, context.getString(used.labelRes()))

    override fun outlier(accuracyM: Int, speedKmh: Int) =
        if (speedKmh == Int.MAX_VALUE) context.getString(R.string.note_outlier_fast, accuracyM)
        else context.getString(R.string.note_outlier, accuracyM, speedKmh)

    override fun impossibleTravel(distanceM: Int, minutes: Int, speedKmh: Int) =
        context.getString(R.string.note_impossible_travel, distanceM, minutes, speedKmh)

    override fun planVsObserved(title: String, planned: String, observed: String, percent: Int) =
        context.getString(R.string.note_plan_vs_observed, title, planned, observed, percent)

    override fun unnamedPlace() = context.getString(R.string.place_unnamed)

    override fun likelyActivity(title: String) = context.getString(R.string.inf_likely_activity, title)

    override fun likelyStayed(place: String) = context.getString(R.string.inf_likely_stayed, place)

    override fun likelyTravel(mode: TravelMode, toPlace: String?, minutes: Int): String {
        val to = toPlace ?: context.getString(R.string.inf_next_place)
        return context.getString(if (mode == TravelMode.WALK) R.string.inf_likely_walked else R.string.inf_likely_rode, to, minutes)
    }

    override fun likelyHomeOvernight() = context.getString(R.string.inf_likely_home_night)

    override fun r1Saw(title: String, planned: String?, observed: String?, percent: Int, evidence: List<String>): List<String> {
        val out = mutableListOf(
            if (planned != null) context.getString(R.string.r1_saw_plan_at, title, planned) else context.getString(R.string.r1_saw_plan, title),
            if (observed != null) context.getString(R.string.r1_saw_present_at, observed, percent) else context.getString(R.string.r1_saw_present, percent),
        )
        if (evidence.isNotEmpty()) {
            out += context.getString(R.string.r1_saw_records, evidence.joinToString(context.getString(R.string.list_separator)))
        }
        out += context.getString(R.string.r1_saw_no_activity)
        return out
    }

    override fun r2Saw(place: String, gapMin: Int) = listOf(
        context.getString(R.string.r2_saw_same_place, place),
        context.getString(R.string.r2_saw_no_points, gapMin),
    )

    override fun r3Saw(from: String?, to: String?, distanceM: Int, gapMin: Int, mode: TravelMode, expectedMin: Int) = listOf(
        context.getString(R.string.r3_saw_places, from ?: unnamedPlace(), to ?: unnamedPlace(), distanceM),
        context.getString(R.string.r3_saw_gap, gapMin),
        context.getString(
            R.string.r3_saw_expected,
            context.getString(if (mode == TravelMode.WALK) R.string.mode_walk else if (mode == TravelMode.CYCLE) R.string.mode_cycle else R.string.mode_vehicle),
            expectedMin,
        ),
    )

    override fun r4Saw(gapStart: String, gapEnd: String) = listOf(context.getString(R.string.r4_saw, gapStart, gapEnd))

    override fun confirmHint(rule: InferenceRule) = context.getString(
        when (rule) {
            InferenceRule.R1_PLANNED_AND_PRESENT -> R.string.confirm_r1
            InferenceRule.R2_CONTINUITY_STAY -> R.string.confirm_r2
            InferenceRule.R3_TRANSIT -> R.string.confirm_r3
            InferenceRule.R4_NIGHT_AT_HOME -> R.string.confirm_r4
        },
    )

    private fun SourceType.labelRes(): Int = when (this) {
        SourceType.PHOTO -> R.string.source_photo
        SourceType.SCREENSHOT -> R.string.source_screenshot
        SourceType.VOICE_NOTE -> R.string.source_voice_note
        SourceType.LOCATION -> R.string.source_location
        SourceType.CALENDAR -> R.string.source_calendar
        SourceType.MESSAGE -> R.string.source_message
        SourceType.DOCUMENT -> R.string.source_document
        SourceType.APP_ACTIVITY -> R.string.source_app_activity
    }

    private fun TimestampSource.labelRes(): Int = when (this) {
        TimestampSource.EXIF_OFFSET -> R.string.ts_exif_offset
        TimestampSource.MEDIASTORE_TAKEN -> R.string.ts_mediastore
        TimestampSource.EXIF_NO_OFFSET -> R.string.ts_exif_short
        TimestampSource.FILENAME -> R.string.ts_filename
        TimestampSource.SYSTEM_EVENT -> R.string.ts_system
        TimestampSource.FILE_MTIME -> R.string.ts_file_time
        TimestampSource.CALENDAR_SCHEDULE -> R.string.ts_calendar
        TimestampSource.USER_CONFIRMED -> R.string.ts_user
    }

    companion object {
        private const val MS_PER_SEC = 1000L
        private const val SEC_PER_MIN = 60
    }
}
