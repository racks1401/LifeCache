package app.lifecache.domain.util

import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.TimeCandidate

object ProvisionalTime {
    // Ties keep the earlier candidate, so adapters list the preferred one first.
    fun pick(candidates: List<TimeCandidate>, config: PipelineConfig = PipelineConfig()): TimeCandidate? =
        candidates.withIndex()
            .maxWithOrNull(compareBy<IndexedValue<TimeCandidate>> { config.quality(it.value.source) }.thenByDescending { it.index })
            ?.value
}
