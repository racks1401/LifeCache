package app.lifecache.data.repo

import app.lifecache.core.time.Clock
import app.lifecache.data.db.LifeCacheDatabase
import app.lifecache.data.db.toDomain
import app.lifecache.domain.model.Contradiction
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.graph.Graph
import app.lifecache.domain.graph.GraphInput
import app.lifecache.domain.graph.GraphLayout
import app.lifecache.domain.model.Edge
import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.model.NodeKind
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Signal
import app.lifecache.domain.pipeline.PipelineTrace
import app.lifecache.domain.pipeline.contradictionKey
import app.lifecache.domain.query.ParsedQuery
import app.lifecache.domain.query.QueryEngine
import app.lifecache.domain.query.QueryParser
import app.lifecache.domain.query.ReconstructionInput
import app.lifecache.domain.query.ReconstructionResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class EvidenceDetail(
    val event: Event,
    val signals: List<Signal>,
    val basisEvents: List<Event>,
    val basisSignals: List<Signal>,
    val conflicts: List<ConflictDetail>,
    val placeLabel: String?,
)

// Claims are ordered so the more reliable one comes first.
data class ConflictDetail(val contradiction: Contradiction, val a: Signal?, val b: Signal?, val bEvent: Event?) {
    val key: String get() = contradictionKey(contradiction.type.name, contradiction.signalIdA, contradiction.signalIdB)
}

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ReconstructionRepository @Inject constructor(
    private val db: LifeCacheDatabase,
    private val pipeline: PipelineRepository,
    private val clock: Clock,
    private val config: PipelineConfig,
) {
    private val engine = QueryEngine(config)

    fun parse(text: String): ParsedQuery = QueryParser(clock, Locale.getDefault()).parse(text)

    suspend fun refresh(mode: DataMode, onStage: (String) -> Unit = {}): PipelineTrace = pipeline.run(mode, onStage)

    fun observe(query: ParsedQuery, mode: DataMode): Flow<ReconstructionResult> {
        val provenance = PipelineRepository.provenanceOf(mode)
        val days = dayKeys(query)
        return combine(
            db.eventDao().eventsForDays(days, provenance),
            db.eventDao().sourcesForDays(days, provenance),
            db.contradictionDao().forDays(days, provenance),
        ) { events, sources, conflicts -> Triple(events, sources, conflicts) }
            .mapLatest { (events, sources, conflicts) ->
                val domain = events.map { it.toDomain() }
                engine.reconstruct(
                    ReconstructionInput(
                        query = query,
                        events = domain,
                        sources = sources.groupBy({ it.eventId }, { it.sourceType }),
                        contradictions = conflicts.map { it.toDomain() },
                        matches = matches(query, days, provenance, domain),
                        nowMs = clock.nowMs(),
                    ),
                )
            }
    }

    fun graph(query: ParsedQuery, mode: DataMode): Flow<Graph> {
        val provenance = PipelineRepository.provenanceOf(mode)
        val days = dayKeys(query)
        return combine(
            db.eventDao().eventsForDays(days, provenance),
            db.edgeDao().forDays(days, provenance),
            db.placeDao().observe(listOf(provenance)),
        ) { events, edges, places -> Triple(events, edges, places) }.mapLatest { (events, edges, places) ->
            val inRange = events.map { it.toDomain() }
                .filter { it.startMs < query.range.endMs && (it.endMs > query.range.startMs || it.startMs >= query.range.startMs) }
            val signalIds = edges.filter { it.toKind == NodeKind.SIGNAL }.map { it.toId }.distinct()
            val documents = signalIds.chunked(SQL_CHUNK).flatMap { db.signalDao().documentsAmong(it) }
            GraphLayout.layout(
                GraphInput(
                    events = inRange,
                    edges = edges.map { Edge(it.fromId, it.toId, it.type, it.weight, it.fromKind, it.toKind) },
                    placeLabels = places.associate { it.id to it.label },
                    documents = documents.associate { it.id to it.title },
                ),
            )
        }
    }

    // Rows are rebuilt on every run, so the sheet follows the stable key rather than the row id.
    fun evidence(key: String, dayKey: String, mode: DataMode): Flow<EvidenceDetail?> =
        db.eventDao().byKey(key, dayKey, PipelineRepository.provenanceOf(mode)).flatMapLatest { e ->
            if (e == null) flowOf(null) else evidence(e.id)
        }

    fun evidence(eventId: Long): Flow<EvidenceDetail?> = db.eventDao().byId(eventId).flatMapLatest { e ->
        if (e == null) return@flatMapLatest flowOf(null)
        val event = e.toDomain()
        combine(
            db.signalDao().signalsForEvent(eventId),
            db.edgeDao().from(eventId),
            db.placeDao().observe(listOf(e.provenance)),
        ) { signals, edges, places -> Triple(signals, edges, places) }.flatMapLatest { (signals, edges, places) ->
            val derived = edges.filter { it.type == EdgeType.DERIVED_FROM }
            val basisEventIds = derived.filter { it.toKind == NodeKind.EVENT }.map { it.toId }
            val basisSignalIds = derived.filter { it.toKind == NodeKind.SIGNAL }.map { it.toId }
            val ids = signals.map { it.id }
            combine(
                db.eventDao().byIds(basisEventIds),
                db.signalDao().byIds(basisSignalIds),
                db.contradictionDao().touching(eventId, ids.ifEmpty { listOf(-1L) }),
            ) { basisEvents, basisSignals, conflicts -> Triple(basisEvents, basisSignals, conflicts) }
                .flatMapLatest { (basisEvents, basisSignals, conflicts) ->
                    val involved = conflicts.flatMap { listOfNotNull(it.signalIdA, it.signalIdB) }.ifEmpty { listOf(-1L) }
                    val conflictEvents = conflicts.mapNotNull { it.eventId }.ifEmpty { listOf(-1L) }
                    combine(db.signalDao().byIds(involved), db.eventDao().byIds(conflictEvents)) { cs, ce ->
                        val byId = cs.associateBy { it.id }
                        val eventsById = ce.associateBy { it.id }
                        EvidenceDetail(
                            event = event,
                            signals = signals.map { it.toDomain() },
                            basisEvents = basisEvents.map { it.toDomain() }.sortedBy { it.startMs },
                            basisSignals = basisSignals.map { it.toDomain() },
                            conflicts = conflicts.map { c ->
                                ConflictDetail(
                                    c.toDomain(), byId[c.signalIdA]?.toDomain(), c.signalIdB?.let { byId[it]?.toDomain() },
                                    c.eventId?.let { eventsById[it]?.toDomain() },
                                )
                            },
                            placeLabel = e.placeId?.let { id -> places.firstOrNull { it.id == id }?.label },
                        )
                    }
                }
        }
    }

    suspend fun feedback(mode: DataMode, targetKey: String, action: Feedback, value: String? = null, contradictionId: Long? = null) =
        pipeline.feedback(mode, targetKey, action, value, contradictionId)

    suspend fun renamePlace(id: Long, label: String) = pipeline.renamePlace(id, label)

    private suspend fun matches(query: ParsedQuery, days: List<String>, provenance: Provenance, events: List<Event>): Map<Long, Double> {
        val words = (query.keywords + listOfNotNull(query.placeHint)).flatMap { it.split(' ') }
            .map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.length > 1 }.distinct()
        if (words.isEmpty()) return emptyMap()
        val fts = words.joinToString(" OR ") { "$it*" }
        val scores = mutableMapOf<Long, Double>()
        runCatching { db.eventDao().searchLabels(fts, provenance, days) }.getOrDefault(emptyList())
            .forEach { scores.merge(it, LABEL_WEIGHT, Double::plus) }
        runCatching { db.signalDao().searchEventIds(fts, provenance, days) }.getOrDefault(emptyList())
            .forEach { scores.merge(it, SIGNAL_WEIGHT, Double::plus) }
        val places = db.placeDao().all(provenance).filter { p -> words.any { p.label.contains(it, ignoreCase = true) } }.map { it.id }.toSet()
        events.filter { it.placeId in places }.forEach { scores.merge(it.id, SIGNAL_WEIGHT, Double::plus) }
        return scores
    }

    private fun dayKeys(query: ParsedQuery): List<String> {
        val zone = clock.zone()
        val first = Instant.ofEpochMilli(query.range.startMs).atZone(zone).toLocalDate()
        val last = Instant.ofEpochMilli(query.range.endMs - 1).atZone(zone).toLocalDate()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.map(LocalDate::toString).toList()
    }

    companion object {
        private const val SQL_CHUNK = 500
        private const val LABEL_WEIGHT = 2.0
        private const val SIGNAL_WEIGHT = 1.0
    }
}
