package app.lifecache.domain.model

import app.lifecache.domain.model.SourceType.APP_ACTIVITY
import app.lifecache.domain.model.SourceType.CALENDAR
import app.lifecache.domain.model.SourceType.DOCUMENT
import app.lifecache.domain.model.SourceType.LOCATION
import app.lifecache.domain.model.SourceType.MESSAGE
import app.lifecache.domain.model.SourceType.PHOTO
import app.lifecache.domain.model.SourceType.SCREENSHOT
import app.lifecache.domain.model.SourceType.VOICE_NOTE
import app.lifecache.domain.model.TimestampSource.CALENDAR_SCHEDULE
import app.lifecache.domain.model.TimestampSource.EXIF_NO_OFFSET
import app.lifecache.domain.model.TimestampSource.EXIF_OFFSET
import app.lifecache.domain.model.TimestampSource.FILENAME
import app.lifecache.domain.model.TimestampSource.FILE_MTIME
import app.lifecache.domain.model.TimestampSource.MEDIASTORE_TAKEN
import app.lifecache.domain.model.TimestampSource.SYSTEM_EVENT
import app.lifecache.domain.model.TimestampSource.USER_CONFIRMED

data class PipelineConfig(
    val stayRadiusM: Double = 150.0,
    val stayMinDurationMin: Int = 8,
    val stayMinPoints: Int = 3,
    val stayMaxPointGapMin: Int = 35,
    val burstWindowSec: Int = 60,
    val episodeAttachPadMin: Int = 5,
    val maxSpeedKmh: Double = 150.0,
    val outlierAccuracyM: Double = 500.0,
    val timeConflictToleranceMin: Int = 10,
    val gapMinForInferenceMin: Int = 6,
    val unknownGapMinMin: Int = 30,
    val inferredConfidenceCap: Double = 0.70,
    val redundancyFactor: Double = 0.5,
    val corroborationBonus: Double = 0.05,
    val contradictionPenaltyPerSeverity: Double = 0.25,
    val placeClusterRadiusM: Double = 100.0,
    val sourceWeight: Map<SourceType, Double> = mapOf(
        PHOTO to 0.85, SCREENSHOT to 0.70, VOICE_NOTE to 0.80, LOCATION to 0.80,
        APP_ACTIVITY to 0.75, MESSAGE to 0.80, DOCUMENT to 0.55, CALENDAR to 0.40,
    ),
    val timestampQuality: Map<TimestampSource, Double> = mapOf(
        EXIF_OFFSET to 1.0, SYSTEM_EVENT to 1.0, USER_CONFIRMED to 1.0, MEDIASTORE_TAKEN to 0.95,
        FILENAME to 0.75, EXIF_NO_OFFSET to 0.70, FILE_MTIME to 0.55, CALENDAR_SCHEDULE to 1.0,
    ),
    val highConfidenceMin: Double = 0.75,
    val mediumConfidenceMin: Double = 0.50,
    val stayEdgeTrimFactor: Double = 0.5,
    val timezoneStepMin: Int = 30,
    val timezoneStepToleranceMin: Int = 2,
    val maxTimezoneShiftMin: Int = 14 * 60,
    val sameFileTimeToleranceSec: Int = 2,
    val sameSessionToleranceSec: Int = 2,
    val timezoneConflictSeverity: Double = 0.3,
    val timeConflictSeverity: Double = 0.5,
    val outlierSeverity: Double = 0.2,
    val impossibleTravelMinSeverity: Double = 0.5,
    val maxCorroborationBonuses: Int = 2,
    val minConfidence: Double = 0.05,
    val maxConfidence: Double = 0.99,
    val accuracyQualityScaleM: Double = 200.0,
    val minAccuracyQuality: Double = 0.2,
    val mentionWindowHours: Int = 24,
    val dayPaddingDays: Int = 1,
    val placeMinVisits: Int = 2,
    val homeMinNights: Int = 3,
    val nightStartHour: Int = 23,
    val nightEndHour: Int = 6,
    val daytimeStartHour: Int = 8,
    val daytimeEndHour: Int = 18,
    val planMismatchMinFraction: Double = 0.5,
    val planVsObservedSeverity: Double = 0.6,
    val r1Base: Double = 0.35,
    val r1OverlapWeight: Double = 0.35,
    val r1PlaceMatchBonus: Double = 0.10,
    val r2Base: Double = 0.55,
    val r2StepPer30Min: Double = 0.10,
    val r2Floor: Double = 0.30,
    val r2StepMin: Int = 30,
    val r2MaxGapMin: Int = 6 * 60,
    val r4MaxGapMin: Int = 14 * 60,
    val r3Confidence: Double = 0.60,
    val r3MinDistanceM: Double = 300.0,
    val r3SlackMin: Int = 10,
    val r4Confidence: Double = 0.55,
    val walkMaxKmh: Double = 7.0,
    val cycleMaxKmh: Double = 25.0,
    val walkSpeedKmh: Double = 5.0,
    val cycleSpeedKmh: Double = 15.0,
    val vehicleSpeedKmh: Double = 40.0,
    val ruleTrustStep: Double = 0.05,
    val ruleTrustMin: Double = 0.7,
    val ruleTrustMax: Double = 1.1,
    val confirmedConfidence: Double = 0.95,
) {
    fun weight(type: SourceType): Double = sourceWeight[type] ?: 0.0

    fun quality(source: TimestampSource): Double = timestampQuality[source] ?: 0.0

    fun band(confidence: Double): ConfidenceBand = when {
        confidence >= highConfidenceMin -> ConfidenceBand.HIGH
        confidence >= mediumConfidenceMin -> ConfidenceBand.MEDIUM
        else -> ConfidenceBand.LOW
    }
}

enum class ConfidenceBand { HIGH, MEDIUM, LOW }
