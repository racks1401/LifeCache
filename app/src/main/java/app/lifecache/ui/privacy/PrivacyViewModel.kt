package app.lifecache.ui.privacy

import android.content.Context
import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.data.db.LifeCacheDatabase
import app.lifecache.data.db.SignalDao
import app.lifecache.data.repo.DataWiper
import app.lifecache.data.repo.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PrivacyUiState(
    val networkPermissions: List<String>? = null,
    val databaseBytes: Long = 0,
    val signalCount: Int = 0,
    val snippets: Boolean = false,
    val screenProtection: Boolean = false,
    val deleting: Boolean = false,
)

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    signalDao: SignalDao,
    private val wiper: DataWiper,
) : ViewModel() {
    private val deleting = MutableStateFlow(false)
    private val wiped = Channel<Unit>(Channel.BUFFERED)
    val deleted: Flow<Unit> = wiped.receiveAsFlow()

    // Read from the installed package, so it reflects what the system actually granted this build.
    private val network: List<String> = context.packageManager
        .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        .requestedPermissions.orEmpty()
        .filter { it == "android.permission.INTERNET" || it == "android.permission.ACCESS_NETWORK_STATE" }

    private val storage = signalDao.countAll().map { count -> count to databaseBytes() }.flowOn(Dispatchers.IO)

    val state: StateFlow<PrivacyUiState> = combine(settings.settings, storage, deleting) { s, (count, bytes), busy ->
        PrivacyUiState(network, bytes, count, s.storeMessageSnippets, s.screenProtection, busy)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), PrivacyUiState())

    private fun databaseBytes(): Long {
        val db = context.getDatabasePath(LifeCacheDatabase.NAME)
        return listOf("", "-wal", "-shm").sumOf { java.io.File(db.path + it).length() }
    }

    fun setSnippets(on: Boolean) {
        viewModelScope.launch { settings.setStoreMessageSnippets(on) }
    }

    fun setScreenProtection(on: Boolean) {
        viewModelScope.launch { settings.setScreenProtection(on) }
    }

    fun deleteEverything() {
        if (deleting.value) return
        deleting.value = true
        viewModelScope.launch {
            try {
                wiper.deleteEverything()
                wiped.send(Unit)
            } finally {
                deleting.value = false
            }
        }
    }
}
