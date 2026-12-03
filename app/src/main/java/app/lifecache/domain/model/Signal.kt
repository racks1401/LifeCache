package app.lifecache.domain.model

import kotlinx.serialization.Serializable

/**
 * One candidate time for a signal, with where it came from.
 * [label] tells apart candidates that share a TimestampSource
 * (for example "date_added" and "date_modified" are both FILE_MTIME).
 */
@Serializable
data class TimeCandidate(
    val epochMs: Long,
    val source: TimestampSource,
    val label: String = source.name.lowercase(),
)

/**
 * A fragment as an adapter read it, before it has a database id.
 * Adapters fill in every time candidate they can find; picking the final
 * time is the aligner's job (later step). [startMs] holds a provisional pick.
 */
data class RawSignal(
    val sourceType: SourceType,
    val externalId: String,
    val kind: SignalKind,
    val startMs: Long,
    val endMs: Long? = null,
    val zoneId: String,
    val timeSource: TimestampSource,
    val timeCandidates: List<TimeCandidate> = emptyList(),
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracyM: Double? = null,
    val title: String,
    val text: String? = null,
    val uri: String? = null,
    val metaJson: String = "{}",
    val provenance: Provenance,
    val contentHash: String? = null,
)

/** A stored, normalized fragment. */
data class Signal(
    val id: Long,
    val sourceType: SourceType,
    val externalId: String,
    val kind: SignalKind,
    val startMs: Long,
    val endMs: Long?,
    val zoneId: String,
    val timeSource: TimestampSource,
    val timeCandidates: List<TimeCandidate>,
    val lat: Double?,
    val lon: Double?,
    val accuracyM: Double?,
    val title: String,
    val text: String?,
    val uri: String?,
    val metaJson: String,
    val provenance: Provenance,
    val contentHash: String?,
    val ingestedAtMs: Long,
)
