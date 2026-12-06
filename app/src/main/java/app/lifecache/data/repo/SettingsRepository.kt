package app.lifecache.data.repo

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.model.SourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class Settings(
    val dataMode: DataMode = DataMode.DEMO,
    val onboardingDone: Boolean = false,
    val disabledSources: Set<SourceType> = emptySet(),
    val storeMessageSnippets: Boolean = false,
    val ocrEnabled: Boolean = true,
    val screenProtection: Boolean = false,
    val documentFolders: Set<String> = emptySet(),
    val smsEnabled: Boolean = false,
    val recentQuestions: List<String> = emptyList(),
) {
    fun isEnabled(type: SourceType) = type !in disabledSources
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private object Keys {
        val dataMode = stringPreferencesKey("data_mode")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val disabledSources = stringSetPreferencesKey("disabled_sources")
        val snippets = booleanPreferencesKey("store_message_snippets")
        val ocr = booleanPreferencesKey("ocr_enabled")
        val screenProtection = booleanPreferencesKey("screen_protection")
        val folders = stringSetPreferencesKey("document_folders")
        val sms = booleanPreferencesKey("sms_enabled")
        val recent = stringPreferencesKey("recent_questions")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            dataMode = p[Keys.dataMode]?.let { runCatching { DataMode.valueOf(it) }.getOrNull() } ?: DataMode.DEMO,
            onboardingDone = p[Keys.onboardingDone] ?: false,
            disabledSources = p[Keys.disabledSources].orEmpty()
                .mapNotNull { runCatching { SourceType.valueOf(it) }.getOrNull() }.toSet(),
            storeMessageSnippets = p[Keys.snippets] ?: false,
            ocrEnabled = p[Keys.ocr] ?: true,
            screenProtection = p[Keys.screenProtection] ?: false,
            documentFolders = p[Keys.folders].orEmpty(),
            smsEnabled = p[Keys.sms] ?: false,
            recentQuestions = p[Keys.recent]?.split(RECENT_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty(),
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setDataMode(mode: DataMode) = context.dataStore.edit { it[Keys.dataMode] = mode.name }

    suspend fun setOnboardingDone(done: Boolean) = context.dataStore.edit { it[Keys.onboardingDone] = done }

    suspend fun setSourceEnabled(type: SourceType, enabled: Boolean) = context.dataStore.edit { p ->
        val current = p[Keys.disabledSources].orEmpty()
        p[Keys.disabledSources] = if (enabled) current - type.name else current + type.name
    }

    suspend fun setStoreMessageSnippets(on: Boolean) = context.dataStore.edit { it[Keys.snippets] = on }

    suspend fun setOcrEnabled(on: Boolean) = context.dataStore.edit { it[Keys.ocr] = on }

    suspend fun setScreenProtection(on: Boolean) = context.dataStore.edit { it[Keys.screenProtection] = on }

    suspend fun clear() = context.dataStore.edit { it.clear() }

    suspend fun addRecentQuestion(text: String) = context.dataStore.edit { p ->
        val current = p[Keys.recent]?.split(RECENT_SEPARATOR).orEmpty()
        p[Keys.recent] = (listOf(text) + current.filter { !it.equals(text, ignoreCase = true) })
            .filter { it.isNotBlank() }.take(MAX_RECENT).joinToString(RECENT_SEPARATOR)
    }

    suspend fun removeRecentQuestion(text: String) = context.dataStore.edit { p ->
        p[Keys.recent] = p[Keys.recent]?.split(RECENT_SEPARATOR).orEmpty()
            .filterNot { it == text }.joinToString(RECENT_SEPARATOR)
    }

    suspend fun setSmsEnabled(on: Boolean) = context.dataStore.edit { it[Keys.sms] = on }

    suspend fun addDocumentFolder(uri: String) = context.dataStore.edit { p ->
        p[Keys.folders] = p[Keys.folders].orEmpty() + uri
    }

    companion object {
        private const val RECENT_SEPARATOR = "\n"
        private const val MAX_RECENT = 5
    }
}
