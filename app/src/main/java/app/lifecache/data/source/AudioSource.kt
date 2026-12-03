package app.lifecache.data.source

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import app.lifecache.core.time.Clock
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
 * Voice notes from recorder folders. Metadata only: the audio is never read or stored.
 * Start = modified time minus duration (recorders write the file when they stop).
 */
class AudioSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) : SignalSource {
    override val type = SourceType.VOICE_NOTE
    override val requiredPermissions: List<String> get() = MediaPermissions.audio

    override suspend fun availability(): SourceAvailability = MediaPermissions.audioAvailability(context)

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        if (availability() != SourceAvailability.GRANTED) return@withContext emptyList()
        val zone = clock.zone()
        val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            @Suppress("DEPRECATION")
            MediaStore.MediaColumns.DATA
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE, pathColumn,
        )
        val selection = "${MediaStore.Audio.Media.DATE_MODIFIED} >= ? AND ${MediaStore.Audio.Media.DATE_MODIFIED} < ?"
        val args = arrayOf((range.startMs / MS_PER_SEC).toString(), (range.endMs / MS_PER_SEC).toString())
        val out = mutableListOf<RawSignal>()
        context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iMod = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iPath = c.getColumnIndexOrThrow(pathColumn)
            while (c.moveToNext()) {
                val path = c.getString(iPath).orEmpty()
                if (!isVoiceNotePath(path)) continue
                val id = c.getLong(iId)
                val modifiedMs = c.getLong(iMod) * MS_PER_SEC
                val durationMs = if (c.isNull(iDur)) 0L else c.getLong(iDur)
                val name = c.getString(iName).orEmpty()
                out += RawSignal(
                    sourceType = type, externalId = "audio:$id", kind = SignalKind.OBSERVED,
                    startMs = modifiedMs - durationMs, endMs = modifiedMs, zoneId = zone.id,
                    timeSource = TimestampSource.FILE_MTIME,
                    timeCandidates = listOf(TimeCandidate(modifiedMs, TimestampSource.FILE_MTIME, "date_modified")),
                    title = name,
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
                    metaJson = Meta.of("durationMs" to durationMs, "path" to path),
                    provenance = Provenance.REAL,
                )
            }
        }
        out
    }

    companion object {
        private const val MS_PER_SEC = 1000L
        private val voiceFolders = listOf("recordings", "voice recorder", "sound recorder")

        fun isVoiceNotePath(path: String): Boolean = voiceFolders.any { path.contains(it, ignoreCase = true) }
    }
}
