package app.lifecache.ui.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.core.time.Clock
import app.lifecache.data.db.IngestStateDao
import app.lifecache.data.db.SignalDao
import android.net.Uri
import app.lifecache.data.repo.DemoLoader
import app.lifecache.data.repo.ImportRepository
import app.lifecache.data.repo.ImportResult
import app.lifecache.data.repo.PipelineRepository
import app.lifecache.domain.pipeline.PipelineTrace
import app.lifecache.data.repo.Settings
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.data.source.SourceRegistry
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.provenances
import app.lifecache.ui.components.SourceStatus
import app.lifecache.worker.IngestScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SourceAction { NONE, GRANT, OPEN_SETTINGS, PICK_FOLDER, SYNC, IMPORT_LOCATION, IMPORT_CHAT }

data class SourceCardState(
    val type: SourceType,
    val status: SourceStatus,
    val total: Int,
    val last7Days: Int,
    val lastSyncMs: Long?,
    val action: SourceAction,
    val enabled: Boolean,
    val permissions: List<String>,
)

data class SmsState(val enabled: Boolean, val needsPermission: Boolean, val permissions: List<String>)

data class SourcesUiState(
    val mode: DataMode = DataMode.DEMO,
    val cards: List<SourceCardState> = emptyList(),
    val busy: Boolean = false,
    val syncing: Boolean = false,
    val sms: SmsState = SmsState(enabled = false, needsPermission = false, permissions = emptyList()),
    val pipelineRunning: Boolean = false,
    val trace: PipelineTrace? = null,
    val message: ImportResult? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SourcesViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val signalDao: SignalDao,
    private val ingestStateDao: IngestStateDao,
    private val registry: SourceRegistry,
    private val demoLoader: DemoLoader,
    private val scheduler: IngestScheduler,
    private val importer: ImportRepository,
    private val pipeline: PipelineRepository,
    private val clock: Clock,
) : ViewModel() {
    private val availability = MutableStateFlow<Map<SourceType, SourceAvailability>>(emptyMap())
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<ImportResult?>(null)

    private data class Extra(val running: Boolean, val traces: Map<DataMode, PipelineTrace>, val message: ImportResult?)

    private val extra = combine(scheduler.pipelineRunning, pipeline.lastTrace, message) { r, t, m -> Extra(r, t, m) }

    private data class Counts(
        val total: Map<SourceType, Int>,
        val recent: Map<SourceType, Int>,
        val lastSync: Map<SourceType, Long>,
    )

    private val counts = settings.settings.map { it.dataMode }.distinctUntilChanged().flatMapLatest { mode ->
        val provs = mode.provenances()
        combine(
            signalDao.countBySource(provs),
            signalDao.countBySourceSince(provs, clock.nowMs() - WEEK_MS),
            ingestStateDao.observe(provs),
        ) { total, recent, states ->
            Counts(
                total.associate { it.sourceType to it.count },
                recent.associate { it.sourceType to it.count },
                states.groupBy { it.sourceType }.mapValues { e -> e.value.maxOf { it.lastSyncMs } },
            )
        }
    }

    val state: StateFlow<SourcesUiState> = combine(
        combine(settings.settings, counts, availability, busy, scheduler.syncing) { s, c, a, b, y -> Base(s, c, a, b, y) },
        extra,
    ) { (s, c, avail, isBusy, syncing), x ->
        SourcesUiState(
            mode = s.dataMode,
            busy = isBusy,
            syncing = syncing,
            sms = SmsState(
                enabled = s.smsEnabled,
                needsPermission = s.smsEnabled && avail[SourceType.MESSAGE] == SourceAvailability.DENIED,
                permissions = registry[SourceType.MESSAGE]?.requiredPermissions.orEmpty(),
            ),
            pipelineRunning = x.running,
            trace = x.traces[s.dataMode],
            message = x.message,
            cards = SourceType.entries.map { type ->
                val adapter = registry[type]
                val imported = (c.total[type] ?: 0) > 0
                val status = when {
                    s.dataMode == DataMode.DEMO -> SourceStatus.DEMO
                    adapter == null -> if (imported) SourceStatus.ACTIVE else SourceStatus.NEEDS_IMPORT
                    type == SourceType.MESSAGE && avail[type] == SourceAvailability.NEEDS_IMPORT ->
                        if (imported) SourceStatus.ACTIVE else SourceStatus.NEEDS_IMPORT
                    !s.isEnabled(type) -> SourceStatus.OFF
                    else -> when (avail[type]) {
                        SourceAvailability.GRANTED -> SourceStatus.ACTIVE
                        SourceAvailability.DENIED -> SourceStatus.NEEDS_PERMISSION
                        SourceAvailability.NEEDS_IMPORT -> SourceStatus.NEEDS_IMPORT
                        SourceAvailability.UNSUPPORTED -> SourceStatus.UNSUPPORTED
                        null -> SourceStatus.NEEDS_PERMISSION
                    }
                }
                SourceCardState(
                    type = type,
                    status = status,
                    total = c.total[type] ?: 0,
                    last7Days = c.recent[type] ?: 0,
                    lastSyncMs = c.lastSync[type],
                    action = actionFor(s.dataMode, type, status),
                    enabled = s.isEnabled(type),
                    permissions = adapter?.requiredPermissions.orEmpty(),
                )
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SourcesUiState())

    private data class Base(
        val s: Settings,
        val c: Counts,
        val avail: Map<SourceType, SourceAvailability>,
        val busy: Boolean,
        val syncing: Boolean,
    )

    private fun actionFor(mode: DataMode, type: SourceType, status: SourceStatus): SourceAction = when {
        mode == DataMode.DEMO -> SourceAction.NONE
        type == SourceType.LOCATION -> SourceAction.IMPORT_LOCATION
        type == SourceType.MESSAGE -> SourceAction.IMPORT_CHAT
        status == SourceStatus.OFF -> SourceAction.NONE
        type == SourceType.DOCUMENT && status != SourceStatus.ACTIVE -> SourceAction.PICK_FOLDER
        type == SourceType.APP_ACTIVITY && status == SourceStatus.NEEDS_PERMISSION -> SourceAction.OPEN_SETTINGS
        status == SourceStatus.NEEDS_PERMISSION -> SourceAction.GRANT
        status == SourceStatus.ACTIVE -> SourceAction.SYNC
        else -> SourceAction.NONE
    }

    fun refreshAvailability() {
        viewModelScope.launch {
            availability.value = registry.real.mapValues { (_, source) ->
                runCatching { source.availability() }.getOrDefault(SourceAvailability.UNSUPPORTED)
            }
        }
    }

    fun setMode(mode: DataMode) {
        viewModelScope.launch { settings.setDataMode(mode) }
    }

    fun setSourceEnabled(type: SourceType, enabled: Boolean) {
        viewModelScope.launch { settings.setSourceEnabled(type, enabled) }
    }

    fun loadDemo() = runBusy {
        demoLoader.load()
        settings.setDataMode(DataMode.DEMO)
    }

    fun importLocation(uri: Uri) = runBusy {
        message.value = importer.importLocation(uri)
        scheduler.runPipeline()
    }

    fun importChat(uri: Uri) = runBusy {
        message.value = importer.importChat(uri)
        scheduler.runPipeline()
    }

    fun dismissMessage() {
        message.value = null
    }

    fun setSmsEnabled(on: Boolean) {
        viewModelScope.launch {
            settings.setSmsEnabled(on)
            refreshAvailability()
        }
    }

    fun runPipeline() = scheduler.runPipeline()

    fun clearDemo() = runBusy { demoLoader.clear() }

    fun syncNow() = scheduler.syncNow()

    fun addDocumentFolder(uri: String) {
        viewModelScope.launch {
            settings.addDocumentFolder(uri)
            refreshAvailability()
            scheduler.syncNow()
        }
    }

    private fun runBusy(block: suspend () -> Unit) {
        if (busy.value) return
        busy.update { true }
        viewModelScope.launch {
            try {
                block()
            } finally {
                busy.update { false }
            }
        }
    }

    companion object {
        private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
