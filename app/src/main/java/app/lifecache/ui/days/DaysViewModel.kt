package app.lifecache.ui.days

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.core.time.Clock
import app.lifecache.data.db.ContradictionDao
import app.lifecache.data.db.ContradictionEntity
import app.lifecache.data.db.EventDao
import app.lifecache.data.db.EventEntity
import app.lifecache.data.db.EventSourceRow
import app.lifecache.data.db.PlaceDao
import app.lifecache.data.db.PlaceEntity
import app.lifecache.data.db.SignalDao
import app.lifecache.data.repo.PipelineRepository
import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.pipeline.ConfidenceScorer
import app.lifecache.data.db.toDomain
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.provenances
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.abs

data class DayCell(val date: LocalDate, val count: Int)

data class SignalRow(
    val signal: Signal,
    val disagreeing: List<TimeCandidate>,
    val duplicateOfMs: Long?,
)

data class SourceGroup(val type: SourceType, val rows: List<SignalRow>)

enum class DaysView { EVENTS, RAW }

data class EventRow(
    val id: Long,
    val kind: EventKind,
    val startMs: Long,
    val endMs: Long,
    val label: String,
    val place: String?,
    val confidence: Double,
    val sources: List<SourceType>,
    val conflicts: List<ContradictionType>,
    val duplicatesHidden: Int,
    val children: List<EventRow> = emptyList(),
)

data class DaysUiState(
    val days: List<DayCell> = emptyList(),
    val selected: LocalDate? = null,
    val groups: List<SourceGroup> = emptyList(),
    val zoneId: String = "UTC",
    val view: DaysView = DaysView.EVENTS,
    val events: List<EventRow> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DaysViewModel @Inject constructor(
    settings: SettingsRepository,
    private val signalDao: SignalDao,
    private val eventDao: EventDao,
    private val contradictionDao: ContradictionDao,
    private val placeDao: PlaceDao,
    private val clock: Clock,
    private val config: PipelineConfig,
) : ViewModel() {
    private val zone = clock.zone()
    private val today = clock.now().atZone(zone).toLocalDate()
    private val selected = MutableStateFlow(today)

    private val view = MutableStateFlow(DaysView.EVENTS)
    private val mode = settings.settings.map { it.dataMode }.distinctUntilChanged()
    private val provenances = mode.map { it.provenances() }

    private val density = provenances.flatMapLatest { provs ->
        val range = TimeRange.ofDays(today, STRIP_DAYS, zone)
        signalDao.daySourceRows(provs, range.startMs, range.endMs).map { rows ->
            val byDay = rows.groupingBy { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() }.eachCount()
            (STRIP_DAYS - 1 downTo 0).map { back ->
                val d = today.minusDays(back.toLong())
                DayCell(d, byDay[d] ?: 0)
            }
        }
    }

    private val groups = combine(provenances, selected) { p, d -> p to d }.flatMapLatest { (provs, day) ->
        val range = TimeRange.ofDay(day, zone)
        signalDao.signalsInRange(provs, range.startMs, range.endMs).map { entities -> group(entities.map { it.toDomain() }) }
    }

    private val events = combine(mode, selected) { m, d -> m to d }.flatMapLatest { (m, day) ->
        val dayKey = day.toString()
        val provenance = PipelineRepository.provenanceOf(m)
        combine(
            eventDao.eventsForDay(dayKey, listOf(provenance)),
            eventDao.sourcesForDay(dayKey, provenance),
            contradictionDao.forDay(dayKey, provenance),
            placeDao.observe(listOf(provenance)),
        ) { evs, sources, conflicts, places -> tree(evs, sources, conflicts, places) }
    }

    val state: StateFlow<DaysUiState> = combine(density, selected, groups, view, events) { days, sel, g, v, ev ->
        DaysUiState(days, sel, g, zone.id, v, ev)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DaysUiState(selected = today, zoneId = zone.id))

    fun select(date: LocalDate) {
        selected.value = date
    }

    fun setView(v: DaysView) {
        view.value = v
    }

    private fun tree(
        events: List<EventEntity>,
        sources: List<EventSourceRow>,
        conflicts: List<ContradictionEntity>,
        places: List<PlaceEntity>,
    ): List<EventRow> {
        val sourcesBy = sources.groupBy({ it.eventId }, { it.sourceType })
        val conflictsBy = conflicts.filter { it.eventId != null }.groupBy({ it.eventId!! }, { it.type })
        val placeBy = places.associate { it.id to it.label }
        fun row(e: EventEntity, children: List<EventRow> = emptyList()) = EventRow(
            id = e.id, kind = e.kind, startMs = e.startMs, endMs = e.endMs, label = e.label,
            place = e.placeId?.let(placeBy::get), confidence = e.confidence,
            sources = sourcesBy[e.id].orEmpty().sortedBy { it.ordinal },
            conflicts = conflictsBy[e.id].orEmpty(),
            duplicatesHidden = ConfidenceScorer.decode(e.breakdownJson)?.hiddenDuplicates ?: 0,
            children = children,
        )
        val visible = events.filterNot { it.hidden }
        val childrenOf = visible.filter { it.parentId != null }.groupBy { it.parentId!! }
        return visible.filter { it.parentId == null }
            .map { e -> row(e, childrenOf[e.id].orEmpty().sortedBy { it.startMs }.map { row(it) }) }
            .sortedWith(compareBy({ it.startMs }, { it.kind }))
    }

    private fun group(signals: List<Signal>): List<SourceGroup> {
        val tolerance = config.timeConflictToleranceMin * MS_PER_MIN
        val firstByHash = HashMap<String, Long>()
        val rows = signals.map { s ->
            val dup = s.contentHash?.let { h -> firstByHash[h].also { if (it == null) firstByHash[h] = s.startMs } }
            SignalRow(
                signal = s,
                disagreeing = s.timeCandidates.filter { abs(it.epochMs - s.startMs) > tolerance }.distinctBy { it.source to it.epochMs },
                duplicateOfMs = dup,
            )
        }

        // Location points are numerous, so they go last.
        return rows.groupBy { it.signal.sourceType }
            .toSortedMap(compareBy<SourceType> { it == SourceType.LOCATION }.thenBy { it.ordinal })
            .map { (type, list) -> SourceGroup(type, list) }
    }

    companion object {
        const val STRIP_DAYS = 14
        private const val MS_PER_MIN = 60_000L
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
