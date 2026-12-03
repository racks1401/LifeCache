package app.lifecache.data.source

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import app.lifecache.core.logging.Logger
import app.lifecache.core.time.Clock
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.Meta
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject

/**
 * Documents in folders the user picked with the system folder picker (SAF).
 * Reads names, types, sizes and modified times only; file contents are never opened.
 */
class DocumentSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
    private val settings: SettingsRepository,
) : SignalSource {
    override val type = SourceType.DOCUMENT
    override val requiredPermissions: List<String> = emptyList()

    override suspend fun availability(): SourceAvailability {
        val persisted = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }
        val folders = settings.current().documentFolders
        return if (folders.any { it in persisted }) SourceAvailability.GRANTED else SourceAvailability.NEEDS_IMPORT
    }

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        val persisted = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }
        val zone = clock.zone()
        val out = mutableListOf<RawSignal>()
        settings.current().documentFolders.filter { it in persisted }.forEach { tree ->
            try {
                val treeUri = tree.toUri()
                walk(treeUri, DocumentsContract.getTreeDocumentId(treeUri), depth = 0) { docId, name, mime, size, modified ->
                    if (modified in range && isDocumentMime(mime)) {
                        out += RawSignal(
                            sourceType = type, externalId = "doc:$docId", kind = SignalKind.OBSERVED,
                            startMs = modified, zoneId = zone.id, timeSource = TimestampSource.FILE_MTIME,
                            timeCandidates = listOf(TimeCandidate(modified, TimestampSource.FILE_MTIME, "last_modified")),
                            title = name, text = name,
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString(),
                            metaJson = Meta.of("mime" to mime, "size" to size),
                            provenance = Provenance.REAL,
                        )
                    }
                }
            } catch (e: SecurityException) {
                Logger.w("Document folder access lost", e)
            } catch (e: IllegalArgumentException) {
                Logger.w("Document folder invalid", e)
            }
        }
        out
    }

    private fun walk(
        treeUri: Uri,
        parentId: String,
        depth: Int,
        onFile: (docId: String, name: String, mime: String, size: Long, modified: Long) -> Unit,
    ) {
        if (depth > MAX_DEPTH) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        context.contentResolver.query(children, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val mime = c.getString(2).orEmpty()
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    walk(treeUri, id, depth + 1, onFile)
                } else {
                    onFile(id, c.getString(1).orEmpty(), mime, if (c.isNull(3)) 0L else c.getLong(3), c.getLong(4))
                }
            }
        }
    }

    companion object {
        /** Root folder is depth 0, so files up to three levels below the picked folder are read. */
        const val MAX_DEPTH = 3

        fun isDocumentMime(mime: String): Boolean =
            mime == "application/pdf" || mime.startsWith("text/") || mime == "application/msword" ||
                mime.startsWith("application/vnd.openxmlformats-officedocument") ||
                mime.startsWith("application/vnd.ms-") || mime.startsWith("application/vnd.oasis.opendocument")
    }
}
