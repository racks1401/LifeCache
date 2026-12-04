package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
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
)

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
)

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
