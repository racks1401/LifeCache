package app.lifecache.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.data.repo.DemoLoader
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.DataMode
import app.lifecache.worker.IngestScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OnboardingPage { WHAT, EVIDENCE, PRIVACY, CHOICE, PERMISSIONS, FINISH }

/** The "Connect my data" walk-through, one permission at a time. */
enum class PermissionStep { PHOTOS, AUDIO, CALENDAR, USAGE, DOCUMENTS }

data class OnboardingUiState(
    val page: OnboardingPage = OnboardingPage.WHAT,
    val step: PermissionStep = PermissionStep.PHOTOS,
    val partialPhotoAccess: Boolean = false,
    val snippets: Boolean = false,
    val busy: Boolean = false,
    val done: Boolean = false,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val demoLoader: DemoLoader,
    private val scheduler: IngestScheduler,
) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    fun next() = _state.update { s ->
        val pages = OnboardingPage.entries
        s.copy(page = pages[minOf(s.page.ordinal + 1, OnboardingPage.CHOICE.ordinal)])
    }

    fun back() = _state.update { s ->
        when (s.page) {
            OnboardingPage.WHAT -> s
            OnboardingPage.PERMISSIONS -> s.copy(page = OnboardingPage.CHOICE)
            OnboardingPage.FINISH -> s.copy(page = OnboardingPage.PERMISSIONS)
            else -> s.copy(page = OnboardingPage.entries[s.page.ordinal - 1])
        }
    }

    fun tryDemo() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            demoLoader.load()
            settings.setDataMode(DataMode.DEMO)
            settings.setOnboardingDone(true)
            _state.update { it.copy(busy = false, done = true) }
        }
    }

    fun connect() = _state.update { it.copy(page = OnboardingPage.PERMISSIONS, step = PermissionStep.PHOTOS) }

    /** Moves past the current permission step, whether it was granted or skipped. */
    fun stepDone(partialPhotos: Boolean = false) = _state.update { s ->
        val nextStep = PermissionStep.entries.getOrNull(s.step.ordinal + 1)
        s.copy(
            step = nextStep ?: s.step,
            page = if (nextStep == null) OnboardingPage.FINISH else s.page,
            partialPhotoAccess = s.partialPhotoAccess || partialPhotos,
        )
    }

    fun addDocumentFolder(uri: String) {
        viewModelScope.launch { settings.addDocumentFolder(uri) }
    }

    fun setSnippets(on: Boolean) = _state.update { it.copy(snippets = on) }

    fun finishConnect() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            settings.setStoreMessageSnippets(_state.value.snippets)
            settings.setDataMode(DataMode.REAL)
            settings.setOnboardingDone(true)
            scheduler.syncNow()
            _state.update { it.copy(busy = false, done = true) }
        }
    }
}
