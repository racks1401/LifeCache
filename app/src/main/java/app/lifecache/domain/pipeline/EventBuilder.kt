package app.lifecache.domain.pipeline

import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.util.Meta
import kotlin.math.abs

data class BuiltDay(
    val events: List<DraftEvent>,
    val contradictions: List<DraftContradiction>,
    val stays: Int,
    val trips: Int,
    val moments: Int,
    val burstsMerged: Int,
    val duplicatesHidden: Int,
)

class EventBuilder(
    private val config: PipelineConfig,
    private val text: EventText,
    private val scorer: ConfidenceScorer,
) {
    private val burstMs = config.burstWindowSec * MS_PER_SEC
    private val padMs = config.episodeAttachPadMin * MS_PER_MIN
    private val mentionMs = config.mentionWindowHours * MS_PER_HOUR
    private val sameSessionMs = config.sameSessionToleranceSec * MS_PER_SEC

    private data class Episode(val draft: DraftEvent, val isStay: Boolean)

    private data class Group(val signals: List<Signal>, val hidden: Int)

    fun build(
        day: TimeRange,
        signals: List<Signal>,
        movement: Movement,
        places: PlaceAssignment,
        contradictions: List<DraftContradiction>,
    ): BuiltDay {
        val open = contradictions.filter { it.resolution == Resolution.PENDING }
        val labels = places.places.associate { it.key to it.label }
        val episodes = movement.stays.mapNotNull { stay ->
            val placeKey = places.placeOf[stay]
            episode("s:${stay.startMs}", stay.startMs, stay.endMs, day, stay.signals, placeKey, text.stayAt(placeKey?.let(labels::get)), open)
                ?.copy(startLat = stay.lat, startLon = stay.lon, endLat = stay.lat, endLon = stay.lon)
                ?.let { Episode(it, isStay = true) }
        } + movement.trips.mapNotNull { trip ->
            val toLabel = places.placeOf[trip.to]?.let(labels::get)
            episode("t:${trip.startMs}", trip.startMs, trip.endMs, day, trip.points.map { it.signal }, null, text.trip(toLabel), open)
                ?.copy(startLat = trip.from.lat, startLon = trip.from.lon, endLat = trip.to.lat, endLon = trip.to.lon)
                ?.let { Episode(it, isStay = false) }
        }

        val observed = signals.filter { it.kind == SignalKind.OBSERVED && it.sourceType != SourceType.LOCATION && it.startMs in day }
            .sortedWith(compareBy({ it.startMs }, { it.id }))
        val (unique, hiddenBy) = dedupe(observed)
        val groups = bursts(unique, hiddenBy)
        val documents = signals.filter { it.sourceType == SourceType.DOCUMENT }
        val moments = groups.map { g -> moment(g, episodes, documents, open) }

        val all = (episodes.map { it.draft } + moments).sortedWith(compareBy({ it.startMs }, { it.kind }, { it.key }))
        val dayContradictions = contradictions.filter { it.atMs in day }.map { c ->
            c.copy(eventKey = c.eventKey ?: (moments + episodes.map { it.draft }).firstOrNull { c.signalIdA in it.signalIds }?.key)
        }
        return BuiltDay(
            events = all,
            contradictions = dayContradictions,
            stays = episodes.count { it.isStay },
            trips = episodes.count { !it.isStay },
            moments = moments.size,
            burstsMerged = groups.sumOf { it.signals.size - 1 },
            duplicatesHidden = hiddenBy.values.sum(),
        )
    }

    private fun episode(
        key: String,
        startMs: Long,
        endMs: Long,
        day: TimeRange,
        support: List<Signal>,
        placeKey: Int?,
        label: String,
        open: List<DraftContradiction>,
    ): DraftEvent? {
        val start = maxOf(startMs, day.startMs)
        val end = minOf(endMs, day.endMs)
        if (end <= start) return null
        val inside = support.filter { it.startMs in start..end || (it.endMs != null && it.startMs < end && it.endMs > start) }
            .ifEmpty { support }
        val breakdown = scorer.score(inside, maxOpenSeverity = severity(inside, open))
        return DraftEvent(
            key = key, kind = EventKind.EPISODE, parentKey = null, startMs = start, endMs = end, placeKey = placeKey,
            label = label, evidenceClass = EvidenceClass.DIRECT, confidence = breakdown.confidence,
            explanation = text.directExplanation(inside.size, inside.map { it.sourceType }.distinct()),
            breakdownJson = ConfidenceScorer.encode(breakdown), signalIds = inside.map { it.id },
            sourceTypes = inside.map { it.sourceType }.toSet(),
        )
    }

    // Usage stats report the same session with starts a second apart on different syncs.
    private fun dedupe(signals: List<Signal>): Pair<List<Signal>, Map<Long, Int>> {
        val firstByHash = mutableMapOf<String, Signal>()
        val lastSession = mutableMapOf<String, Signal>()
        val hidden = mutableMapOf<Long, Int>()
        val unique = signals.filter { s ->
            if (s.sourceType == SourceType.APP_ACTIVITY) {
                val key = Meta.read(s.metaJson)["package"] ?: s.title
                val prev = lastSession[key]
                if (prev != null && abs(s.startMs - prev.startMs) <= sameSessionMs) {
                    hidden.merge(prev.id, 1, Int::plus)
                    return@filter false
                }
                lastSession[key] = s
            }
            val hash = s.contentHash ?: return@filter true
            val first = firstByHash[hash]
            if (first == null) {
                firstByHash[hash] = s
                true
            } else {
                hidden.merge(first.id, 1, Int::plus)
                false
            }
        }
        return unique to hidden
    }

    private fun bursts(signals: List<Signal>, hiddenBy: Map<Long, Int>): List<Group> =
        signals.groupBy(::burstKey).values.flatMap { same ->
            val out = mutableListOf<MutableList<Signal>>()
            for (s in same) {
                val last = out.lastOrNull()
                if (last != null && s.startMs - last.last().startMs <= burstMs) last += s else out += mutableListOf(s)
            }
            out.map { g -> Group(g, g.sumOf { hiddenBy[it.id] ?: 0 }) }
        }.sortedWith(compareBy({ it.signals.first().startMs }, { it.signals.first().id }))

    private fun burstKey(s: Signal): String {
        val meta = Meta.read(s.metaJson)
        return when (s.sourceType) {
            SourceType.APP_ACTIVITY -> "${s.sourceType}:${meta["package"] ?: s.title}"
            SourceType.MESSAGE -> "${s.sourceType}:${meta["thread"] ?: s.title}"
            SourceType.DOCUMENT, SourceType.VOICE_NOTE -> "${s.sourceType}:${s.id}"
            else -> s.sourceType.name
        }
    }

    private fun moment(g: Group, episodes: List<Episode>, documents: List<Signal>, open: List<DraftContradiction>): DraftEvent {
        val first = g.signals.first()
        val geo = g.signals.firstOrNull { it.lat != null && it.lon != null }
        val start = first.startMs
        val end = g.signals.maxOf { it.endMs ?: it.startMs }
        val parent = parentFor(start, episodes)
        val (label, mention) = labelFor(g.signals, documents)
        val corroboration = if (parent?.isStay == true && parent.draft.placeKey != null) 1 else 0
        val breakdown = scorer.score(g.signals, corroboration, severity(g.signals, open), g.hidden)
        return DraftEvent(
            key = "m:${first.id}", kind = EventKind.MOMENT, parentKey = parent?.draft?.key, startMs = start, endMs = end,
            placeKey = parent?.draft?.placeKey, label = label, evidenceClass = EvidenceClass.DIRECT,
            confidence = breakdown.confidence,
            explanation = text.directExplanation(g.signals.size, g.signals.map { it.sourceType }.distinct()),
            breakdownJson = ConfidenceScorer.encode(breakdown), signalIds = g.signals.map { it.id },
            sourceTypes = g.signals.map { it.sourceType }.toSet(), hiddenDuplicates = g.hidden, mentionsSignalId = mention,
            startLat = geo?.lat, startLon = geo?.lon, endLat = geo?.lat, endLon = geo?.lon,
        )
    }

    private fun parentFor(ms: Long, episodes: List<Episode>): Episode? {
        val padded = episodes.filter { ms >= it.draft.startMs - padMs && ms <= it.draft.endMs + padMs }
        return padded.minWithOrNull(
            compareBy<Episode> { if (ms >= it.draft.startMs && ms <= it.draft.endMs) 0 else 1 }
                .thenBy { if (it.isStay) 0 else 1 }
                .thenBy { minOf(abs(ms - it.draft.startMs), abs(ms - it.draft.endMs)) }
                .thenBy { it.draft.key },
        )
    }

    private fun labelFor(group: List<Signal>, documents: List<Signal>): Pair<String, Long?> {
        val s = group.first()
        val meta = Meta.read(s.metaJson)
        return when (s.sourceType) {
            SourceType.PHOTO -> text.photos(group.size) to null
            SourceType.SCREENSHOT -> text.screenshots(group.size) to null
            SourceType.VOICE_NOTE -> {
                val duration = meta["durationMs"]?.toLongOrNull() ?: ((s.endMs ?: s.startMs) - s.startMs)
                text.audio(duration) to null
            }
            SourceType.APP_ACTIVITY -> text.openedApp(s.title) to null
            SourceType.DOCUMENT -> text.documentSaved(s.title) to null
            SourceType.MESSAGE -> {
                val thread = meta["thread"]?.takeIf { it.isNotBlank() } ?: s.title
                val attached = group.firstNotNullOfOrNull { Meta.read(it.metaJson)["attachment"]?.takeIf(String::isNotBlank) }
                val doc = attached?.let { name ->
                    documents.filter { it.title.equals(name, ignoreCase = true) && abs(it.startMs - s.startMs) <= mentionMs }
                        .minByOrNull { abs(it.startMs - s.startMs) }
                }
                if (doc != null) text.sharedDocument(doc.title, thread) to doc.id else text.messages(thread, group.size) to null
            }
            SourceType.LOCATION, SourceType.CALENDAR -> s.title to null
        }
    }

    private fun severity(signals: List<Signal>, open: List<DraftContradiction>): Double {
        val ids = signals.map { it.id }.toSet()
        return open.filter { it.signalIdA in ids || it.signalIdB in ids }.maxOfOrNull { it.severity } ?: 0.0
    }

    companion object {
        private const val MS_PER_SEC = 1_000L
        private const val MS_PER_MIN = 60_000L
        private const val MS_PER_HOUR = 3_600_000L
    }
}
