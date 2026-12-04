package app.lifecache.domain.pipeline

import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SignalContribution(
    val signalId: Long,
    val source: SourceType,
    val weight: Double,
    val quality: Double,
    val contribution: Double,
)

@Serializable
data class ScoreBreakdown(
    val signals: List<SignalContribution>,
    val base: Double,
    val corroborationBonus: Double,
    val penaltyFactor: Double,
    val confidence: Double,
    val hiddenDuplicates: Int = 0,
    val rule: InferenceRule? = null,
    val ruleTrust: Double? = null,
    val cap: Double? = null,
    val timeSource: TimestampSource? = null,
)

class ConfidenceScorer(private val config: PipelineConfig) {

    // extraCorroboration counts outside support, such as the episode a moment sits in.
    fun score(
        signals: List<Signal>,
        extraCorroboration: Int = 0,
        maxOpenSeverity: Double = 0.0,
        hiddenDuplicates: Int = 0,
    ): ScoreBreakdown {
        val seen = mutableMapOf<SourceType, Int>()
        val parts = signals.sortedWith(compareBy({ it.sourceType }, { -quality(it) }, { it.id })).map { s ->
            val n = seen.merge(s.sourceType, 1, Int::plus)!!
            val w = config.weight(s.sourceType) * if (n > 1) config.redundancyFactor else 1.0
            val q = quality(s)
            SignalContribution(s.id, s.sourceType, w, q, w * q)
        }
        val base = 1 - parts.fold(1.0) { acc, p -> acc * (1 - p.contribution) }
        val extraTypes = (signals.map { it.sourceType }.distinct().size - 1).coerceAtLeast(0) + extraCorroboration
        val bonus = config.corroborationBonus * extraTypes.coerceAtMost(config.maxCorroborationBonuses)
        val penalty = 1 - config.contradictionPenaltyPerSeverity * maxOpenSeverity
        val confidence = ((base + bonus) * penalty).coerceIn(config.minConfidence, config.maxConfidence)
        return ScoreBreakdown(parts, base, bonus, penalty, confidence, hiddenDuplicates)
    }

    fun quality(s: Signal): Double {
        val q = config.quality(s.timeSource)
        if (s.sourceType != SourceType.LOCATION) return q
        val acc = s.accuracyM ?: return q
        return q * (1 - acc / config.accuracyQualityScaleM).coerceIn(config.minAccuracyQuality, 1.0)
    }

    companion object {
        private val json = Json { encodeDefaults = true }

        fun encode(b: ScoreBreakdown): String = json.encodeToString(ScoreBreakdown.serializer(), b)
        fun decode(s: String): ScoreBreakdown? = runCatching { json.decodeFromString(ScoreBreakdown.serializer(), s) }.getOrNull()
    }
}
