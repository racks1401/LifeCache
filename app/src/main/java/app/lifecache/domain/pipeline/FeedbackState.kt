package app.lifecache.domain.pipeline

import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.model.FeedbackEntry
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.TimestampSource

// Latest choice per target wins; feedback is keyed by stable event and contradiction keys.
class FeedbackState(entries: List<FeedbackEntry>, private val config: PipelineConfig) {
    private val sorted = entries.filter { it.targetKey != null }.sortedWith(compareBy({ it.createdAtMs }, { it.id }))
    private val verdict = sorted.filter { it.action == Feedback.CONFIRM || it.action == Feedback.REJECT }
        .associate { it.targetKey!! to it.action }
    private val renames = sorted.filter { it.action == Feedback.RENAME && !it.value.isNullOrBlank() }
        .associate { it.targetKey!! to it.value!! }
    private val resolutions = sorted.filter { it.action in RESOLVING }.associate { it.targetKey!! to it.action }

    fun isConfirmed(key: String) = verdict[key] == Feedback.CONFIRM
    fun isRejected(key: String) = verdict[key] == Feedback.REJECT
    fun rename(key: String): String? = renames[key]

    fun resolution(contradictionKey: String): Resolution? = when (resolutions[contradictionKey]) {
        Feedback.TRUST_A -> Resolution.USER_TRUSTED_A
        Feedback.TRUST_B -> Resolution.USER_TRUSTED_B
        Feedback.KEEP_BOTH -> Resolution.USER_KEEP_BOTH
        else -> null
    }

    fun trustedA(): Set<String> = resolutions.filterValues { it == Feedback.TRUST_A }.keys
    fun trustedB(): Set<String> = resolutions.filterValues { it == Feedback.TRUST_B }.keys

    fun trust(rule: InferenceRule): Double {
        val prefix = "${DraftEvent.INFERRED_PREFIX}${rule.name}:"
        val mine = verdict.filterKeys { it.startsWith(prefix) }.values
        val net = mine.count { it == Feedback.CONFIRM } - mine.count { it == Feedback.REJECT }
        return (1 + config.ruleTrustStep * net).coerceIn(config.ruleTrustMin, config.ruleTrustMax)
    }

    fun apply(c: DraftContradiction): DraftContradiction = resolution(c.key)?.let { c.copy(resolution = it) } ?: c

    // Applies confirm, reject and rename to a built event.
    fun apply(e: DraftEvent): DraftEvent {
        var out = e
        rename(e.key)?.let { out = out.copy(label = it) }
        if (isRejected(e.key)) out = out.copy(hidden = true)
        if (isConfirmed(e.key)) {
            val breakdown = ConfidenceScorer.decode(out.breakdownJson)
                ?.copy(confidence = config.confirmedConfidence, timeSource = TimestampSource.USER_CONFIRMED)
            out = out.copy(
                evidenceClass = EvidenceClass.DIRECT, userConfirmed = true, confidence = config.confirmedConfidence,
                breakdownJson = breakdown?.let(ConfidenceScorer::encode) ?: out.breakdownJson,
            )
        }
        return out
    }

    fun fingerprint(): String = sorted.joinToString("\n") { "${it.targetKey}|${it.action}|${it.value}|${it.createdAtMs}" }

    companion object {
        private val RESOLVING = setOf(Feedback.TRUST_A, Feedback.TRUST_B, Feedback.KEEP_BOTH)
    }
}
