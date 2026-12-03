package app.lifecache.data.source

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import app.lifecache.core.logging.Logger
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.ExifTime
import app.lifecache.domain.util.FilenameTimestamp
import java.io.IOException
import java.time.ZoneId

/** One row from MediaStore.Images, metadata only. */
data class ImageRow(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val takenMs: Long?,
    val addedMs: Long,
    val modifiedMs: Long,
    val sizeBytes: Long,
    val path: String,
) {
    val isScreenshot: Boolean
        get() = path.contains("Screenshots", ignoreCase = true) || displayName.startsWith("Screenshot", ignoreCase = true)
}

data class ExifInfo(val time: TimeCandidate?, val lat: Double?, val lon: Double?)

/**
 * Reads image metadata from MediaStore. With Android 14 partial access only the
 * user-selected subset comes back, which needs no special handling here.
 */
class ImageMediaReader(private val context: Context) {

    fun query(range: TimeRange): List<ImageRow> {
        val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            @Suppress("DEPRECATION")
            MediaStore.MediaColumns.DATA
        }
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.SIZE,
            pathColumn,
        )
        val selection = "(${MediaStore.Images.Media.DATE_TAKEN} >= ? AND ${MediaStore.Images.Media.DATE_TAKEN} < ?) OR " +
            "(${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.DATE_ADDED} < ?)"
        val args = arrayOf(
            range.startMs.toString(), range.endMs.toString(),
            (range.startMs / MS_PER_SEC).toString(), (range.endMs / MS_PER_SEC).toString(),
        )
        val rows = mutableListOf<ImageRow>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, selection, args,
            "${MediaStore.Images.Media.DATE_ADDED} ASC",
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val iModified = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val iPath = c.getColumnIndexOrThrow(pathColumn)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                rows += ImageRow(
                    id = id,
                    uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                    displayName = c.getString(iName).orEmpty(),
                    takenMs = if (c.isNull(iTaken)) null else c.getLong(iTaken).takeIf { it > 0 },
                    addedMs = c.getLong(iAdded) * MS_PER_SEC,
                    modifiedMs = c.getLong(iModified) * MS_PER_SEC,
                    sizeBytes = c.getLong(iSize),
                    path = c.getString(iPath).orEmpty(),
                )
            }
        }
        return rows
    }

    /** Reads EXIF from the original file so GPS is not redacted (needs ACCESS_MEDIA_LOCATION). */
    fun readExif(row: ImageRow, zone: ZoneId, canReadLocation: Boolean): ExifInfo {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canReadLocation) {
            MediaStore.setRequireOriginal(row.uri)
        } else {
            row.uri
        }
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val time = ExifTime.parse(
                    exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                    exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                    zone,
                )
                val latLon = exif.latLong
                ExifInfo(time, latLon?.getOrNull(0), latLon?.getOrNull(1))
            } ?: ExifInfo(null, null, null)
        } catch (e: IOException) {
            Logger.w("EXIF read failed", e)
            ExifInfo(null, null, null)
        } catch (e: SecurityException) {
            Logger.w("EXIF original not allowed", e)
            ExifInfo(null, null, null)
        } catch (e: UnsupportedOperationException) {
            Logger.w("EXIF original not supported", e)
            ExifInfo(null, null, null)
        }
    }

    /** Time candidates in order of preference; the provisional pick uses the quality table. */
    fun candidates(row: ImageRow, exif: TimeCandidate?, zone: ZoneId): List<TimeCandidate> = buildList {
        if (exif?.source == TimestampSource.EXIF_OFFSET) add(exif)
        row.takenMs?.let { add(TimeCandidate(it, TimestampSource.MEDIASTORE_TAKEN, "date_taken")) }
        FilenameTimestamp.parse(row.displayName, zone)?.let { add(TimeCandidate(it, TimestampSource.FILENAME, "filename")) }
        if (exif?.source == TimestampSource.EXIF_NO_OFFSET) add(exif)
        add(TimeCandidate(row.addedMs, TimestampSource.FILE_MTIME, "date_added"))
        add(TimeCandidate(row.modifiedMs, TimestampSource.FILE_MTIME, "date_modified"))
    }

    companion object {
        const val MS_PER_SEC = 1000L
    }
}
