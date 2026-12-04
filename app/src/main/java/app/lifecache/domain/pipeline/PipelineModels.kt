package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.FeedbackEntry
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.Place
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SourceType

data class PipelineInput(
    val signals: List<Signal>,
    val places: List<Place>,
    val previousHashes: Map<String, String>,
    val provenance: Provenance,
    val feedback: List<FeedbackEntry> = emptyList(),
)

data class DraftContradiction(
    val type: ContradictionType,
    val signalIdA: Long,
    val signalIdB: Long?,
    val severity: Double,
    val resolution: Resolution,
    val note: String,
    val detailJson: String,
    val atMs: Long,
    val eventKey: String? = null,
) {
    val key: String get() = contradictionKey(type.name, signalIdA, signalIdB)
}

fun contradictionKey(type: String, a: Long, b: Long?) = "c:$type:$a:${b ?: "-"}"

data class DraftEvent(
    val key: String,
    val kind: EventKind,
    val parentKey: String?,
    val startMs: Long,
    val endMs: Long,
    val placeKey: Int?,
    val label: String,
    val evidenceClass: EvidenceClass,
    val confidence: Double,
    val explanation: String,
    val breakdownJson: String,
    val signalIds: List<Long>,
    val sourceTypes: Set<SourceType>,
    val hiddenDuplicates: Int = 0,
    val mentionsSignalId: Long? = null,
    val ruleId: InferenceRule? = null,
    val hidden: Boolean = false,
    val userConfirmed: Boolean = false,
    val derivedFromKeys: List<String> = emptyList(),
    val derivedFromSignals: List<Long> = emptyList(),
    val startLat: Double? = null,
    val startLon: Double? = null,
    val endLat: Double? = null,
    val endLon: Double? = null,
) {
    val isStay: Boolean get() = key.startsWith(STAY_PREFIX)
    val isTopLevel: Boolean get() = parentKey == null

    companion object {
        const val STAY_PREFIX = "s:"
        const val TRIP_PREFIX = "t:"
        const val MOMENT_PREFIX = "m:"
        const val INFERRED_PREFIX = "i:"
    }
}

sealed interface NodeRef {
    data class Event(val key: String) : NodeRef
    data class Signal(val id: Long) : NodeRef
    data class Place(val key: Int) : NodeRef
}

data class DraftEdge(val from: NodeRef, val to: NodeRef, val type: EdgeType, val weight: Double = 1.0)

// key is stable inside one run; id is set for places already stored.
data class PlaceDraft(
    val key: Int,
    val id: Long?,
    val label: String,
    val centerLat: Double,
    val centerLon: Double,
    val radiusM: Double,
    val visitCount: Int,
    val labelSource: LabelSource,
)

data class DayOutput(
    val dayKey: String,
    val hash: String,
    val events: List<DraftEvent>,
    val contradictions: List<DraftContradiction>,
    val edges: List<DraftEdge> = emptyList(),
)

data class PipelineTrace(
    val daysTotal: Int = 0,
    val daysProcessed: Int = 0,
    val daysSkipped: Int = 0,
    val signalsIn: Int = 0,
    val timesCorrected: Int = 0,
    val timestampConflicts: Int = 0,
    val trackPoints: Int = 0,
    val outliersDropped: Int = 0,
    val impossibleTravel: Int = 0,
    val stays: Int = 0,
    val trips: Int = 0,
    val moments: Int = 0,
    val burstsMerged: Int = 0,
    val duplicatesHidden: Int = 0,
    val places: Int = 0,
    val events: Int = 0,
    val inferred: Int = 0,
    val contradictions: Int = 0,
    val edges: Int = 0,
    val stageMs: Map<String, Long> = emptyMap(),
) {
    val didWork: Boolean get() = daysProcessed > 0
}

data class PipelineOutput(
    val days: List<DayOutput>,
    val places: List<PlaceDraft>,
    val trace: PipelineTrace,
    val replacesAutoPlaces: Boolean = false,
)
