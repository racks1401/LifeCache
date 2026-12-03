package app.lifecache.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class TimeCandidate(
    val epochMs: Long,
    val source: TimestampSource,
    // Tells apart candidates with the same source, like date_added and date_modified.
    val label: String = source.name.lowercase(),
)

// startMs is a provisional pick; the aligner decides the final time.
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
