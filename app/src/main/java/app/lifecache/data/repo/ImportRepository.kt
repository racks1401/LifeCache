package app.lifecache.data.repo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.lifecache.core.time.Clock
import app.lifecache.data.source.ChatImportSource
import app.lifecache.data.source.SignalSource
import app.lifecache.data.source.TimelineImportSource
import app.lifecache.domain.importer.ChatExportParser
import app.lifecache.domain.importer.UnknownFormatException
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.TimeRange
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.toList
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ImportResult {
    data class Done(val read: Int, val inserted: Int, val thread: String?) : ImportResult
    data class WrongFormat(val chat: Boolean) : ImportResult
    data object CannotOpen : ImportResult
}

@Singleton
class ImportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ingestor: Ingestor,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    suspend fun importLocation(uri: Uri): ImportResult =
        run(TimelineImportSource(context, clock, uri), chat = false, thread = null)

    suspend fun importChat(uri: Uri): ImportResult {
        val thread = ChatExportParser.threadFromFileName(displayName(uri) ?: DEFAULT_NAME)
        val source = ChatImportSource(context, clock, uri, thread, settings.current().storeMessageSnippets)
        return run(source, chat = true, thread = thread)
    }

    private suspend fun run(source: SignalSource, chat: Boolean, thread: String?): ImportResult {
        val now = clock.nowMs()
        val range = TimeRange(now - WINDOW_DAYS * DAY_MS, now + DAY_MS)
        return when (val r = ingestor.ingest(listOf(source), range, Provenance.IMPORTED).toList().last()) {
            is IngestProgress.Done -> ImportResult.Done(r.read, r.inserted, thread)
            is IngestProgress.Failed ->
                if (r.errorClass == UnknownFormatException::class.java.simpleName) ImportResult.WrongFormat(chat) else ImportResult.CannotOpen
            else -> ImportResult.CannotOpen
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    companion object {
        const val WINDOW_DAYS = 90L
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val DEFAULT_NAME = "Chat"
    }
}
