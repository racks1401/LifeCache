package app.lifecache.domain.util

import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.TimeCandidate

/**
 * Picks the highest-quality candidate as a provisional start time at ingest.
 * The aligner revisits this in the pipeline (agreement checks, timezone fixes).
 * Ties keep the earlier candidate in the list, so adapters list preferred ones first.
 */
object ProvisionalTime {
    fun pick(candidates: List<TimeCandidate>, config: PipelineConfig = PipelineConfig()): TimeCandidate? =
        candidates.withIndex()
            .maxWithOrNull(compareBy<IndexedValue<TimeCandidate>> { config.quality(it.value.source) }.thenByDescending { it.index })
            ?.value
}
