package app.lifecache.data.source

import android.content.Context
import android.net.Uri
import app.lifecache.core.time.Clock
import app.lifecache.domain.importer.ChatExportParser
import app.lifecache.domain.importer.LocationHistoryParser
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.time.Instant

// Reads one file the user picked. The parser streams; only records inside the range are kept.
class TimelineImportSource(
    private val context: Context,
    private val clock: Clock,
    private val uri: Uri,
) : SignalSource {
    override val type = SourceType.LOCATION
    override val requiredPermissions: List<String> = emptyList()

    override suspend fun availability() = SourceAvailability.NEEDS_IMPORT

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        val out = mutableListOf<RawSignal>()
        val stream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        stream.bufferedReader().use { reader ->
            LocationHistoryParser(clock.zone()).parse(reader) { s -> if (inRange(s, range)) out += s }
        }
        out
    }
}

class ChatImportSource(
    private val context: Context,
    private val clock: Clock,
    private val uri: Uri,
    private val thread: String,
    private val storeSnippets: Boolean,
) : SignalSource {
    override val type = SourceType.MESSAGE
    override val requiredPermissions: List<String> = emptyList()

    override suspend fun availability() = SourceAvailability.NEEDS_IMPORT

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        val out = mutableListOf<RawSignal>()
        val stream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        stream.bufferedReader().use { reader ->
            ChatExportParser(clock.zone(), storeSnippets).parse(reader, thread) { s -> if (inRange(s, range)) out += s }
        }
        out
    }
}

private fun inRange(s: RawSignal, range: TimeRange) = s.startMs < range.endMs && (s.endMs ?: s.startMs) >= range.startMs
