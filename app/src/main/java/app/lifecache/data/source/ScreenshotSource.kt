package app.lifecache.data.source

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.graphics.scale
import app.lifecache.core.logging.Logger
import app.lifecache.core.time.Clock
import app.lifecache.data.db.SignalDao
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.util.ContentHash
import app.lifecache.domain.util.Meta
import app.lifecache.domain.util.ProvisionalTime
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import kotlin.coroutines.resume

/**
 * Screenshots with on-device OCR (ML Kit bundled model, no download).
 * OCR runs once per file: if a stored signal has the same id and size, its text is reused.
 */
class ScreenshotSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
    private val config: PipelineConfig,
    private val settings: SettingsRepository,
    private val signalDao: SignalDao,
) : SignalSource {
    override val type = SourceType.SCREENSHOT
    override val requiredPermissions: List<String> get() = MediaPermissions.images
    private val reader = ImageMediaReader(context)

    override suspend fun availability(): SourceAvailability = MediaPermissions.imageAvailability(context)

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        if (availability() != SourceAvailability.GRANTED) return@withContext emptyList()
        val zone = clock.zone()
        val ocrEnabled = settings.current().ocrEnabled
        val recognizer = if (ocrEnabled) TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) else null
        try {
            reader.query(range).filter { it.isScreenshot }.mapNotNull { row ->
                val externalId = "media:${row.id}"
                val candidates = reader.candidates(row, null, zone)
                val pick = ProvisionalTime.pick(candidates, config) ?: return@mapNotNull null
                val cached = signalDao.cachedText(Provenance.REAL, type, externalId)
                    ?.takeIf { Meta.read(it.metaJson)["size"] == row.sizeBytes.toString() }
                val hash = cached?.contentHash ?: hash(row.uri, row.sizeBytes)
                val text = cached?.text ?: recognizer?.let { ocr(it, row.uri) }
                RawSignal(
                    sourceType = type, externalId = externalId, kind = SignalKind.OBSERVED,
                    startMs = pick.epochMs, zoneId = zone.id, timeSource = pick.source, timeCandidates = candidates,
                    title = row.displayName, text = text?.take(MAX_OCR_CHARS), uri = row.uri.toString(),
                    metaJson = Meta.of("displayName" to row.displayName, "path" to row.path, "size" to row.sizeBytes),
                    provenance = Provenance.REAL, contentHash = hash,
                )
            }
        } finally {
            recognizer?.close()
        }
    }

    private fun hash(uri: Uri, size: Long): String? = try {
        context.contentResolver.openInputStream(uri)?.use { ContentHash.of(it, size) }
    } catch (e: IOException) {
        Logger.w("Screenshot hash failed", e)
        null
    }

    private suspend fun ocr(recognizer: com.google.mlkit.vision.text.TextRecognizer, uri: Uri): String? {
        val bitmap = decodeDownscaled(uri) ?: return null
        return try {
            suspendCancellableCoroutine { cont ->
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { cont.resume(it.text.trim().ifEmpty { null }) }
                    .addOnFailureListener { e ->
                        Logger.w("OCR failed", e)
                        cont.resume(null)
                    }
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** Decodes with a power-of-two sample size, then scales so the long edge is at most [MAX_OCR_EDGE_PX]. */
    private fun decodeDownscaled(uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longEdge = maxOf(bounds.outWidth, bounds.outHeight)
        if (longEdge <= 0) {
            null
        } else {
            var sample = 1
            while (longEdge / (sample * 2) >= MAX_OCR_EDGE_PX) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            decoded?.let { scaleToFit(it) }
        }
    } catch (e: IOException) {
        Logger.w("Screenshot decode failed", e)
        null
    }

    private fun scaleToFit(bitmap: Bitmap): Bitmap {
        val longEdge = maxOf(bitmap.width, bitmap.height)
        if (longEdge <= MAX_OCR_EDGE_PX) return bitmap
        val scale = MAX_OCR_EDGE_PX.toFloat() / longEdge
        val scaled = bitmap.scale((bitmap.width * scale).toInt(), (bitmap.height * scale).toInt())
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    companion object {
        const val MAX_OCR_EDGE_PX = 1280
        const val MAX_OCR_CHARS = 500
    }
}
