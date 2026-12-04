package app.lifecache.domain.model

data class Event(
    val id: Long,
    val kind: EventKind,
    val parentId: Long?,
    val startMs: Long,
    val endMs: Long,
    val placeId: Long?,
    val label: String,
    val evidenceClass: EvidenceClass,
    val confidence: Double,
    val ruleId: InferenceRule?,
    val explanation: String,
    val breakdownJson: String,
    val userConfirmed: Boolean,
    val hidden: Boolean,
    val provenance: Provenance,
    val dayKey: String,
    val key: String = "",
)

data class Place(
    val id: Long,
    val label: String,
    val centerLat: Double,
    val centerLon: Double,
    val radiusM: Double,
    val visitCount: Int,
    val labelSource: LabelSource,
    val provenance: Provenance,
)

data class Contradiction(
    val id: Long,
    val type: ContradictionType,
    val signalIdA: Long,
    val signalIdB: Long?,
    val eventId: Long?,
    val severity: Double,
    val resolution: Resolution,
    val note: String,
    val detailJson: String,
)

enum class NodeKind { EVENT, SIGNAL, PLACE }

data class Edge(
    val fromId: Long,
    val toId: Long,
    val type: EdgeType,
    val weight: Double,
    val fromKind: NodeKind = NodeKind.EVENT,
    val toKind: NodeKind = NodeKind.EVENT,
)

data class FeedbackEntry(
    val id: Long,
    val eventId: Long?,
    val contradictionId: Long?,
    val action: Feedback,
    val createdAtMs: Long,
    // Event or contradiction key that stays the same across pipeline runs.
    val targetKey: String? = null,
    val value: String? = null,
)
