package app.lifecache.ui.days

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.core.time.Clock
import app.lifecache.data.db.SignalDao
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

/** One raw signal as shown in the temporary Days view. */
data class SignalRow(
    val signal: Signal,
    /** Candidates that disagree with the chosen time by more than the conflict tolerance. */
    val disagreeing: List<TimeCandidate>,
    /** Start time of an earlier signal with the same content hash, if any. */
    val duplicateOfMs: Long?,
)

data class SourceGroup(val type: SourceType, val rows: List<SignalRow>)

data class DaysUiState(
    val days: List<DayCell> = emptyList(),
    val selected: LocalDate? = null,
    val groups: List<SourceGroup> = emptyList(),
    val zoneId: String = "UTC",
)

/** Temporary raw view used to verify ingestion. Replaced by the reconstruction view later. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DaysViewModel @Inject constructor(
    settings: SettingsRepository,
    private val signalDao: SignalDao,
    private val clock: Clock,
    private val config: PipelineConfig,
) : ViewModel() {
    private val zone = clock.zone()
    private val today = clock.now().atZone(zone).toLocalDate()
    private val selected = MutableStateFlow(today)

    private val provenances = settings.settings.map { it.dataMode.provenances() }.distinctUntilChanged()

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

    val state: StateFlow<DaysUiState> = combine(density, selected, groups) { days, sel, g ->
        DaysUiState(days, sel, g, zone.id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DaysUiState(selected = today, zoneId = zone.id))

    fun select(date: LocalDate) {
        selected.value = date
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
        // Location points are numerous; list them last so the other sources stay easy to scan.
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
