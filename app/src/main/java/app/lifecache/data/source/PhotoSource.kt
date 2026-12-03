package app.lifecache.data.source

import android.Manifest
import android.content.Context
import android.os.Build
import app.lifecache.core.time.Clock
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.util.Meta
import app.lifecache.domain.util.ProvisionalTime
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject

/** Camera photos (screenshots excluded). Stores URI and metadata only, never the image. */
class PhotoSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
    private val config: PipelineConfig,
) : SignalSource {
    override val type = SourceType.PHOTO
    override val requiredPermissions: List<String> get() = MediaPermissions.images
    private val reader = ImageMediaReader(context)

    override suspend fun availability(): SourceAvailability = MediaPermissions.imageAvailability(context)

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        if (availability() != SourceAvailability.GRANTED) return@withContext emptyList()
        val zone = clock.zone()
        val canReadLocation = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            MediaPermissions.granted(context, Manifest.permission.ACCESS_MEDIA_LOCATION)
        reader.query(range).filterNot { it.isScreenshot }.mapNotNull { row ->
            val exif = reader.readExif(row, zone, canReadLocation)
            val candidates = reader.candidates(row, exif.time, zone)
            val pick = ProvisionalTime.pick(candidates, config) ?: return@mapNotNull null
            RawSignal(
                sourceType = type, externalId = "media:${row.id}", kind = SignalKind.OBSERVED,
                startMs = pick.epochMs, zoneId = zone.id, timeSource = pick.source, timeCandidates = candidates,
                lat = exif.lat, lon = exif.lon, accuracyM = null,
                title = row.displayName, uri = row.uri.toString(),
                metaJson = Meta.of("displayName" to row.displayName, "path" to row.path, "size" to row.sizeBytes),
                provenance = Provenance.REAL,
            )
        }
    }
}
