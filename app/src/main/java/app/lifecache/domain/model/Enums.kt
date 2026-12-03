package app.lifecache.domain.model

enum class SourceType { PHOTO, SCREENSHOT, VOICE_NOTE, LOCATION, CALENDAR, MESSAGE, DOCUMENT, APP_ACTIVITY }

enum class SignalKind { OBSERVED, PLANNED }

enum class TimestampSource {
    EXIF_OFFSET, MEDIASTORE_TAKEN, EXIF_NO_OFFSET, FILENAME, SYSTEM_EVENT,
    FILE_MTIME, CALENDAR_SCHEDULE, USER_CONFIRMED
}

enum class Provenance { REAL, IMPORTED, DEMO }

enum class EvidenceClass { DIRECT, INFERRED }

enum class EventKind { EPISODE, MOMENT }

enum class ContradictionType { IMPOSSIBLE_TRAVEL, LOCATION_OUTLIER, TIMESTAMP_CONFLICT, PLAN_VS_OBSERVED }

enum class Resolution { AUTO, PENDING, USER_TRUSTED_A, USER_TRUSTED_B, USER_KEEP_BOTH }

enum class InferenceRule { R1_PLANNED_AND_PRESENT, R2_CONTINUITY_STAY, R3_TRANSIT, R4_NIGHT_AT_HOME }

enum class EdgeType { NEXT, AT_PLACE, PRODUCED, MENTIONS, DERIVED_FROM, CONFLICTS_WITH }

enum class Feedback { CONFIRM, REJECT, RENAME, TRUST_A, TRUST_B, KEEP_BOTH }

enum class DataMode { DEMO, REAL }

enum class LabelSource { AUTO, USER }

/** Whether a source can currently be read. */
enum class SourceAvailability { GRANTED, DENIED, NEEDS_IMPORT, UNSUPPORTED }

/** Which provenances belong to a data mode. DEMO data is never mixed with real data. */
fun DataMode.provenances(): List<Provenance> = when (this) {
    DataMode.DEMO -> listOf(Provenance.DEMO)
    DataMode.REAL -> listOf(Provenance.REAL, Provenance.IMPORTED)
}
