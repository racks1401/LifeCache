package app.lifecache.ui.reconstruction

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import app.lifecache.core.logging.Logger
import app.lifecache.data.export.PdfExporter
import app.lifecache.data.export.PdfReport
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import app.lifecache.core.time.Clock
import app.lifecache.domain.graph.Graph
import kotlinx.coroutines.CancellationException
import app.lifecache.data.repo.ConflictDetail
import app.lifecache.data.repo.EvidenceDetail
import app.lifecache.data.repo.ReconstructionRepository
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.query.ParsedQuery
import app.lifecache.domain.query.QueryParser
import app.lifecache.domain.query.QuerySpan
import app.lifecache.domain.query.ReconstructionResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

enum class ResultView { TIMELINE, GRAPH }

data class ReconstructionUiState(
    val query: ParsedQuery? = null,
    val result: ReconstructionResult? = null,
    val refreshing: Boolean = false,
    val view: ResultView = ResultView.TIMELINE,
    val selected: Pair<String, String>? = null,
    val evidence: EvidenceDetail? = null,
    val graph: Graph? = null,
    val failed: Boolean = false,
    val zoneId: String = "UTC",
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReconstructionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: ReconstructionRepository,
    settings: SettingsRepository,
    private val clock: Clock,
    private val exporter: PdfExporter,
) : ViewModel() {
    private val exports = Channel<Uri?>(Channel.BUFFERED)
    val exported: Flow<Uri?> = exports.receiveAsFlow()

    private val query = MutableStateFlow<ParsedQuery?>(null)
    private val refreshing = MutableStateFlow(false)
    private val view = MutableStateFlow(ResultView.TIMELINE)
    private val selected = MutableStateFlow<Pair<String, String>?>(null)
    private val mode = settings.settings.map { it.dataMode }.distinctUntilChanged()

    private val result = query.flatMapLatest { q ->
        if (q == null) flowOf(null) else mode.flatMapLatest { m -> repo.observe(q, m) }
    }
    private val failed = MutableStateFlow(false)

    // The graph is only built while its tab is open.
    private val graph = combine(query, view) { q, v -> q.takeIf { v == ResultView.GRAPH } }.flatMapLatest { q ->
        if (q == null) flowOf(null) else mode.flatMapLatest { m -> repo.graph(q, m) }
    }

    private val evidence = combine(selected, mode) { s, m -> s to m }.flatMapLatest { (s, m) ->
        if (s == null) flowOf(null) else repo.evidence(s.first, s.second, m)
    }

    private data class ScreenSelection(
        val query: ParsedQuery?,
        val refreshing: Boolean,
        val view: ResultView,
        val selected: Pair<String, String>?,
    )

    private val screenSelection = combine(query, refreshing, view, selected, ::ScreenSelection)

    val state: StateFlow<ReconstructionUiState> = combine(
        screenSelection,
        result,
        evidence,
        graph,
        failed,
    ) { screen, result, evidence, graph, failed ->
        ReconstructionUiState(
            query = screen.query,
            result = result?.takeIf { it.query == screen.query },
            refreshing = screen.refreshing,
            view = screen.view,
            selected = screen.selected,
            evidence = evidence?.takeIf { it.event.key == screen.selected?.first },
            graph = graph,
            failed = failed,
            zoneId = clock.zone().id,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ReconstructionUiState(zoneId = clock.zone().id))

    init {
        savedState.get<String>(QUERY_ARG)?.let(::load)
    }

    fun load(text: String) {
        val parsed = repo.parse(text)
        if (parsed == query.value) return
        query.value = parsed
        refresh()
    }

    fun loadDay(date: LocalDate) {
        val parsed = QueryParser(clock, Locale.getDefault()).forDay(date)
        if (parsed == query.value) return
        query.value = parsed
        selected.value = null
        refresh()
    }

    fun editSpan(span: QuerySpan) {
        val current = query.value ?: return
        query.value = QueryParser(clock, Locale.getDefault()).withSpan(current, span)
        refresh()
    }

    fun setView(v: ResultView) {
        view.value = v
    }

    fun select(e: Event?) {
        selected.value = e?.let { it.key to it.dayKey }
    }

    fun confirm(e: Event) = act(e.key, Feedback.CONFIRM)
    fun reject(e: Event) {
        selected.value = null
        act(e.key, Feedback.REJECT)
    }

    fun rename(e: Event, label: String, placeId: Long?) {
        viewModelScope.launch {
            val m = mode.first()
            if (placeId != null) {
                repo.renamePlace(placeId, label)
                repo.refresh(m)
            } else {
                repo.feedback(m, e.key, Feedback.RENAME, label)
            }
        }
    }

    fun resolve(c: ConflictDetail, action: Feedback) = act(c.key, action, c.contradiction.id)

    private fun act(key: String, action: Feedback, contradictionId: Long? = null) {
        viewModelScope.launch { repo.feedback(mode.first(), key, action, contradictionId = contradictionId) }
    }

    fun retry() = refresh()

    fun export(report: PdfReport) {
        viewModelScope.launch {
            val uri = try {
                exporter.export(report)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("Report export failed", e)
                null
            }
            exports.send(uri)
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            failed.value = false
            try {
                repo.refresh(mode.first())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("Pipeline failed", e)
                failed.value = true
            } finally {
                refreshing.value = false
            }
        }
    }

    companion object {
        const val QUERY_ARG = "query"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
