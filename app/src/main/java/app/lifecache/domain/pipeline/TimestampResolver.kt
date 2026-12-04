package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.Meta
import kotlin.math.abs
import kotlin.math.roundToInt

data class ResolvedTime(val signal: Signal, val conflict: DraftContradiction?)

class TimestampResolver(private val config: PipelineConfig, private val text: EventText) {
    private val toleranceMs = config.timeConflictToleranceMin * MS_PER_MIN

    private data class Scored(val index: Int, val candidate: TimeCandidate, val source: TimestampSource) {
        val epochMs get() = candidate.epochMs
    }

    fun resolve(signal: Signal): ResolvedTime {
        if (signal.timeCandidates.size < 2) return ResolvedTime(signal, null)
        val scored = effectiveSources(signal.timeCandidates)
        val groups = scored.map { anchor -> scored.filter { abs(it.epochMs - anchor.epochMs) <= toleranceMs } }
        val best = groups.withIndex().maxWith(
            compareBy<IndexedValue<List<Scored>>> { groupScore(it.value) }
                .thenBy { g -> g.value.maxOf { quality(it) } }
                .thenByDescending { it.index },
        ).value
        val chosen = best.withIndex()
            .maxWith(compareBy<IndexedValue<Scored>> { quality(it.value) }.thenByDescending { it.value.index }).value
        val delta = chosen.epochMs - signal.startMs
        val resolved = signal.copy(
            startMs = chosen.epochMs,
            endMs = signal.endMs?.plus(delta),
            timeSource = chosen.candidate.source,
        )
        return ResolvedTime(resolved, conflict(signal.id, chosen, best, scored))
    }

    // MediaStore copies the file time when a photo has no usable EXIF, so it is not independent then.
    private fun effectiveSources(candidates: List<TimeCandidate>): List<Scored> {
        val fileTimes = candidates.filter { it.source == TimestampSource.FILE_MTIME }
        val hasExif = candidates.any { it.source == TimestampSource.EXIF_NO_OFFSET || it.source == TimestampSource.EXIF_OFFSET }
        val sameMs = config.sameFileTimeToleranceSec * MS_PER_SEC
        return candidates.mapIndexed { i, c ->
            val copiesFileTime = c.source == TimestampSource.MEDIASTORE_TAKEN && hasExif &&
                fileTimes.any { abs(it.epochMs - c.epochMs) <= sameMs }
            Scored(i, c, if (copiesFileTime) TimestampSource.FILE_MTIME else c.source)
        }
    }

    private fun quality(s: Scored) = config.quality(s.source)

    private fun groupScore(group: List<Scored>): Double =
        group.groupBy { it.source }.values.sumOf { same -> same.maxOf { quality(it) } }

    private fun conflict(signalId: Long, chosen: Scored, group: List<Scored>, all: List<Scored>): DraftContradiction? {
        val chosenQuality = quality(chosen)
        val rejected = all.filter { it !in group }
            .filter { it.source != TimestampSource.FILE_MTIME || chosenQuality <= quality(it) }
            .maxWithOrNull(compareBy<Scored> { quality(it) }.thenByDescending { it.index }) ?: return null
        val shiftMs = chosen.epochMs - rejected.epochMs
        val shiftMin = (shiftMs.toDouble() / MS_PER_MIN).roundToInt()
        val step = config.timezoneStepMin
        val rem = abs(shiftMin) % step
        val isZoneStep = abs(shiftMin) <= config.maxTimezoneShiftMin &&
            (rem <= config.timezoneStepToleranceMin || step - rem <= config.timezoneStepToleranceMin)
        val used = group.map { it.candidate.source }.distinct()
        val detail = Meta.of(
            "chosenMs" to chosen.epochMs, "chosenSource" to chosen.candidate.source.name,
            "rejectedMs" to rejected.epochMs, "rejectedSource" to rejected.candidate.source.name,
            "shiftMin" to shiftMin, "zoneStep" to isZoneStep,
        )
        return if (isZoneStep) {
            val rounded = (shiftMin.toDouble() / step).roundToInt() * step
            DraftContradiction(
                ContradictionType.TIMESTAMP_CONFLICT, signalId, null, config.timezoneConflictSeverity, Resolution.AUTO,
                text.timezoneShift(rounded, used, rejected.candidate.source), detail, chosen.epochMs,
            )
        } else {
            DraftContradiction(
                ContradictionType.TIMESTAMP_CONFLICT, signalId, null, config.timeConflictSeverity, Resolution.AUTO,
                text.timeConflict(abs(shiftMin), chosen.candidate.source, rejected.candidate.source), detail, chosen.epochMs,
            )
        }
    }

    companion object {
        const val MS_PER_MIN = 60_000L
        const val MS_PER_SEC = 1_000L
    }
}
