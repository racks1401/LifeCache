package app.lifecache.ui.ask

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.core.logging.Logger
import app.lifecache.core.time.Clock
import kotlinx.coroutines.CancellationException
import app.lifecache.data.db.SignalDao
import app.lifecache.data.repo.ReconstructionRepository
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.provenances
import app.lifecache.domain.pipeline.PipelineRunner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import javax.inject.Inject

sealed interface Suggestion {
    val query: String

    data object Yesterday : Suggestion { override val query = "yesterday" }
    data object ThisMorning : Suggestion { override val query = "this morning" }
    data object Today : Suggestion { override val query = "today" }
    data class LastWeekday(val day: DayOfWeek) : Suggestion { override val query = "last ${day.name.lowercase()}" }
}

data class AskUiState(
    val running: Boolean = false,
    val stagesDone: Set<String> = emptySet(),
    val suggestions: List<Suggestion> = emptyList(),
    val recent: List<String> = emptyList(),
    val sourceCounts: Map<SourceType, Int> = emptyMap(),
    val failed: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AskViewModel @Inject constructor(
    private val repo: ReconstructionRepository,
    private val settings: SettingsRepository,
    signalDao: SignalDao,
    private val clock: Clock,
) : ViewModel() {
    private val running = MutableStateFlow(false)
    private val stages = MutableStateFlow<Set<String>>(emptySet())
    private val failed = MutableStateFlow(false)
    private val navigation = Channel<String>(Channel.BUFFERED)
    val navigate: Flow<String> = navigation.receiveAsFlow()

    private val mode = settings.settings.map { it.dataMode }.distinctUntilChanged()

    private val counts = mode.flatMapLatest { m ->
        signalDao.countBySource(m.provenances()).map { rows -> rows.associate { it.sourceType to it.count } }
    }

    private val suggestions = mode.flatMapLatest { m ->
        val zone = clock.zone()
        val today = clock.now().atZone(zone).toLocalDate()
        val week = TimeRange.ofDays(today, SUGGESTION_DAYS.toInt(), zone)
        signalDao.daySourceRows(m.provenances(), week.startMs, week.endMs).map { rows ->
            val byDay = rows.groupingBy { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() }.eachCount()
            val noon = today.atTime(NOON, 0).atZone(zone).toInstant().toEpochMilli()
            val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
            buildList {
                if ((byDay[today.minusDays(1)] ?: 0) > 0) add(Suggestion.Yesterday)
                val busiest = (2L until SUGGESTION_DAYS).map { today.minusDays(it) }
                    .filter { (byDay[it] ?: 0) > 0 }.maxByOrNull { byDay[it] ?: 0 }
                busiest?.let { add(Suggestion.LastWeekday(it.dayOfWeek)) }
                when {
                    rows.any { it.startMs in todayStart until noon } -> add(Suggestion.ThisMorning)
                    (byDay[today] ?: 0) > 0 -> add(Suggestion.Today)
                }
            }
        }
    }

    private val progress = combine(running, stages, failed) { r, s, f -> Triple(r, s, f) }

    val state: StateFlow<AskUiState> = combine(progress, suggestions, settings.settings, counts) { (r, s, f), sg, set, c ->
        AskUiState(r, s, sg, set.recentQuestions, c, f)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AskUiState())

    fun submit(text: String) {
        val question = text.trim()
        if (question.isEmpty() || running.value) return
        viewModelScope.launch {
            running.value = true
            stages.value = emptySet()
            failed.value = false
            val started = clock.nowMs()
            try {
                repo.refresh(mode.first()) { stage -> if (stage in PipelineRunner.PROGRESS) stages.update { it + stage } }
                stages.value = PipelineRunner.PROGRESS.toSet()
                // Keeps the stage row readable when nothing needed rebuilding.
                val remaining = MIN_DISPLAY_MS - (clock.nowMs() - started)
                if (remaining > 0) delay(remaining)
                settings.addRecentQuestion(question)
                navigation.send(question)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("Question failed", e)
                stages.value = emptySet()
                failed.value = true
            } finally {
                running.value = false
            }
        }
    }

    fun removeRecentQuestion(text: String) {
        viewModelScope.launch { settings.removeRecentQuestion(text) }
    }

    companion object {
        const val MIN_DISPLAY_MS = 400L
        private const val SUGGESTION_DAYS = 8L
        private const val NOON = 12
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
