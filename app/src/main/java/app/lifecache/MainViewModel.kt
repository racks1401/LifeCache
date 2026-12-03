package app.lifecache

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.data.repo.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface MainUiState {
    data object Loading : MainUiState
    data class Ready(val onboardingDone: Boolean, val screenProtection: Boolean) : MainUiState
}

@HiltViewModel
class MainViewModel @Inject constructor(settings: SettingsRepository) : ViewModel() {
    val state: StateFlow<MainUiState> = settings.settings
        .map { MainUiState.Ready(it.onboardingDone, it.screenProtection) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MainUiState.Loading)
}
