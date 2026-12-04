package app.lifecache.data.repo

import androidx.room.withTransaction
import app.lifecache.core.time.Clock
import app.lifecache.data.db.ContradictionEntity
import app.lifecache.data.db.EdgeEntity
import app.lifecache.data.db.EventEntity
import app.lifecache.data.db.EventSignalEntity
import app.lifecache.data.db.LifeCacheDatabase
import app.lifecache.data.db.PipelineDayEntity
import app.lifecache.data.db.PlaceEntity
import app.lifecache.data.db.toDomain
import app.lifecache.domain.model.DataMode
import app.lifecache.data.db.FeedbackEntity
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.model.FeedbackEntry
import app.lifecache.domain.model.NodeKind
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.pipeline.NodeRef
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Place
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.provenances
import app.lifecache.domain.pipeline.DayOutput
import app.lifecache.domain.pipeline.EventText
import app.lifecache.domain.pipeline.PipelineInput
import app.lifecache.domain.pipeline.PipelineRunner
import app.lifecache.domain.pipeline.PipelineTrace
import app.lifecache.domain.pipeline.PlaceDraft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.temporal.ChronoUnit

class PipelineRepository(
    private val db: LifeCacheDatabase,
    private val clock: Clock,
    private val config: PipelineConfig,
    text: EventText,
) {
    private val runner = PipelineRunner(clock, config, text)
    private val mutex = Mutex()
    private val _lastTrace = MutableStateFlow<Map<DataMode, PipelineTrace>>(emptyMap())
    val lastTrace: StateFlow<Map<DataMode, PipelineTrace>> = _lastTrace

    suspend fun run(mode: DataMode, onStage: (String) -> Unit = {}): PipelineTrace = mutex.withLock {
        val range = rangeFor(mode) ?: return@withLock PipelineTrace().also { remember(mode, it) }
        val output = provenanceOf(mode)
        val padMs = config.dayPaddingDays * DAY_MS
        val signals = db.signalDao().signalsBetween(mode.provenances(), range.startMs - padMs, range.endMs + padMs).map { it.toDomain() }
        val places = db.placeDao().all(output).map { it.toDomain() }
        val hashes = db.pipelineDayDao().all(output).associate { it.dayKey to it.hash }
        val feedback = db.feedbackDao().all(output).map {
            FeedbackEntry(it.id, it.eventId, it.contradictionId, it.action, it.createdAtMs, it.targetKey, it.value)
        }
        val result = runner.runForRange(range, PipelineInput(signals, places, hashes, output, feedback), onStage)
        if (result.trace.didWork) {
            db.withTransaction {
                if (result.replacesAutoPlaces) db.placeDao().deleteAuto(output)
                val placeIds = savePlaces(result.places, output)
                result.days.forEach { saveDay(it, output, placeIds) }
            }
        }
        result.trace.also { remember(mode, it) }
    }

    suspend fun renamePlace(id: Long, label: String) = db.placeDao().rename(id, label)

    // Applied to the stored rows at once so the screen updates, then made durable by the next run.
    suspend fun feedback(mode: DataMode, targetKey: String, action: Feedback, value: String? = null, contradictionId: Long? = null) {
        val provenance = provenanceOf(mode)
        db.withTransaction {
            db.feedbackDao().insert(FeedbackEntity(eventId = null, contradictionId = contradictionId, action = action, createdAtMs = clock.nowMs(), targetKey = targetKey, value = value, provenance = provenance))
            when (action) {
                Feedback.CONFIRM -> db.eventDao().confirm(targetKey, provenance, config.confirmedConfidence)
                Feedback.REJECT -> db.eventDao().hide(targetKey, provenance)
                Feedback.RENAME -> if (!value.isNullOrBlank()) db.eventDao().rename(targetKey, provenance, value)
                Feedback.TRUST_A -> contradictionId?.let { db.contradictionDao().resolve(it, Resolution.USER_TRUSTED_A) }
                Feedback.TRUST_B -> contradictionId?.let { db.contradictionDao().resolve(it, Resolution.USER_TRUSTED_B) }
                Feedback.KEEP_BOTH -> contradictionId?.let { db.contradictionDao().resolve(it, Resolution.USER_KEEP_BOTH) }
            }
        }
        run(mode)
    }

    suspend fun clear(provenance: Provenance) = db.withTransaction {
        db.edgeDao().deleteFromProvenance(provenance)
        db.eventDao().unlinkByProvenance(provenance)
        db.eventDao().clearByProvenance(provenance)
        db.contradictionDao().clearByProvenance(provenance)
        db.pipelineDayDao().clearByProvenance(provenance)
        db.feedbackDao().clearByProvenance(provenance)
    }

    private fun remember(mode: DataMode, trace: PipelineTrace) {
        _lastTrace.value = _lastTrace.value + (mode to trace)
    }

    private suspend fun rangeFor(mode: DataMode): TimeRange? {
        val zone = clock.zone()
        val today = clock.now().atZone(zone).toLocalDate()
        return when (mode) {
            DataMode.REAL -> TimeRange.ofDays(today, REAL_DAYS, zone)
            DataMode.DEMO -> {
                val first = db.signalDao().bounds(mode.provenances()).minMs ?: return null
                val firstDay = Instant.ofEpochMilli(first).atZone(zone).toLocalDate()
                TimeRange.ofDays(today, (ChronoUnit.DAYS.between(firstDay, today) + 1).toInt(), zone)
            }
        }
    }

    private suspend fun savePlaces(drafts: List<PlaceDraft>, provenance: Provenance): Map<Int, Long> {
        val dao = db.placeDao()
        return drafts.associate { d ->
            val entity = PlaceEntity(
                id = d.id ?: 0, label = d.label, centerLat = d.centerLat, centerLon = d.centerLon, radiusM = d.radiusM,
                visitCount = d.visitCount, labelSource = d.labelSource, provenance = provenance,
            )
            d.key to (d.id?.also { dao.update(entity) } ?: dao.insert(entity))
        }
    }

    private suspend fun saveDay(day: DayOutput, provenance: Provenance, placeIds: Map<Int, Long>) {
        db.edgeDao().deleteFromDay(day.dayKey, provenance)
        db.eventDao().unlinkDay(day.dayKey, provenance)
        db.eventDao().deleteDay(day.dayKey, provenance)
        db.contradictionDao().deleteDay(day.dayKey, provenance)

        val ids = mutableMapOf<String, Long>()
        val ordered = day.events.sortedBy { if (it.kind == EventKind.EPISODE) 0 else 1 }
        for (e in ordered) {
            ids[e.key] = db.eventDao().insertAll(
                listOf(
                    EventEntity(
                        kind = e.kind, parentId = e.parentKey?.let(ids::get), startMs = e.startMs, endMs = e.endMs,
                        placeId = e.placeKey?.let(placeIds::get), label = e.label, evidenceClass = e.evidenceClass,
                        confidence = e.confidence, ruleId = e.ruleId, explanation = e.explanation, breakdownJson = e.breakdownJson,
                        userConfirmed = e.userConfirmed, hidden = e.hidden, provenance = provenance, dayKey = day.dayKey,
                        eventKey = e.key,
                    ),
                ),
            ).single()
        }
        db.eventDao().link(day.events.flatMap { e -> e.signalIds.map { EventSignalEntity(ids.getValue(e.key), it) } })
        fun node(ref: NodeRef): Pair<NodeKind, Long>? = when (ref) {
            is NodeRef.Event -> ids[ref.key]?.let { NodeKind.EVENT to it }
            is NodeRef.Signal -> NodeKind.SIGNAL to ref.id
            is NodeRef.Place -> placeIds[ref.key]?.let { NodeKind.PLACE to it }
        }
        db.edgeDao().insertAll(
            day.edges.mapNotNull { edge ->
                val (fk, fid) = node(edge.from) ?: return@mapNotNull null
                val (tk, tid) = node(edge.to) ?: return@mapNotNull null
                EdgeEntity(fid, tid, edge.type, edge.weight, fk, tk, day.dayKey, provenance)
            },
        )
        db.contradictionDao().insertAll(
            day.contradictions.map { c ->
                ContradictionEntity(
                    type = c.type, signalIdA = c.signalIdA, signalIdB = c.signalIdB, eventId = c.eventKey?.let(ids::get),
                    severity = c.severity, resolution = c.resolution, note = c.note, detailJson = c.detailJson,
                    dayKey = day.dayKey, provenance = provenance,
                )
            },
        )
        db.pipelineDayDao().put(PipelineDayEntity(day.dayKey, provenance, day.hash, clock.nowMs()))
    }

    private fun PlaceEntity.toDomain() = Place(id, label, centerLat, centerLon, radiusM, visitCount, labelSource, provenance)

    companion object {
        const val REAL_DAYS = 14
        private const val DAY_MS = 24L * 60 * 60 * 1000

        fun provenanceOf(mode: DataMode): Provenance = if (mode == DataMode.DEMO) Provenance.DEMO else Provenance.REAL
    }
}
