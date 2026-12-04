package app.lifecache.domain.eval

import kotlin.math.abs

data class Interval(val startMs: Long, val endMs: Long, val place: String?)

data class Scored(val confidence: Double, val correct: Boolean)

data class ReliabilityBin(val from: Double, val to: Double, val count: Int, val meanConfidence: Double, val accuracy: Double)

object Metrics {
    private const val MIN_LENGTH_MS = 60_000L

    // Overlap is measured against the longer of the two, so a long guess cannot claim a short fact.
    fun matches(predicted: Interval, truth: Interval, minOverlap: Double = 0.5): Boolean {
        if (predicted.place != truth.place) return false
        val pEnd = maxOf(predicted.endMs, predicted.startMs + MIN_LENGTH_MS)
        val tEnd = maxOf(truth.endMs, truth.startMs + MIN_LENGTH_MS)
        val overlap = (minOf(pEnd, tEnd) - maxOf(predicted.startMs, truth.startMs)).coerceAtLeast(0)
        val longer = maxOf(pEnd - predicted.startMs, tEnd - truth.startMs)
        return overlap >= minOverlap * longer
    }

    fun ratio(hits: Int, total: Int): Double = if (total == 0) 0.0 else hits.toDouble() / total

    fun boundaryErrorMin(pairs: List<Pair<Interval, Interval>>): Double {
        if (pairs.isEmpty()) return 0.0
        return pairs.sumOf { (p, t) -> (abs(p.startMs - t.startMs) + abs(p.endMs - t.endMs)) / 2.0 } / pairs.size / MIN_LENGTH_MS
    }

    fun reliability(items: List<Scored>, bins: Int = 5): List<ReliabilityBin> = (0 until bins).map { i ->
        val from = i.toDouble() / bins
        val to = (i + 1).toDouble() / bins
        val inside = items.filter { s -> minOf((s.confidence * bins).toInt(), bins - 1) == i }
        ReliabilityBin(
            from, to, inside.size,
            if (inside.isEmpty()) 0.0 else inside.sumOf { it.confidence } / inside.size,
            ratio(inside.count { it.correct }, inside.size),
        )
    }

    fun expectedCalibrationError(items: List<Scored>, bins: Int = 5): Double {
        if (items.isEmpty()) return 0.0
        return reliability(items, bins).sumOf { abs(it.meanConfidence - it.accuracy) * it.count } / items.size
    }
}
