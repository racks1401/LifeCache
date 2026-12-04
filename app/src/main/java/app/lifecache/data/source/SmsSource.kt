package app.lifecache.data.source

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import app.lifecache.R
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

// Off until the user turns it on; addresses are never read.
class SmsSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
    private val settings: SettingsRepository,
) : SignalSource {
    override val type = SourceType.MESSAGE
    override val requiredPermissions = listOf(Manifest.permission.READ_SMS)

    override suspend fun availability(): SourceAvailability = when {
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) -> SourceAvailability.UNSUPPORTED
        !settings.current().smsEnabled -> SourceAvailability.NEEDS_IMPORT
        MediaPermissions.granted(context, Manifest.permission.READ_SMS) -> SourceAvailability.GRANTED
        else -> SourceAvailability.DENIED
    }

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        if (availability() != SourceAvailability.GRANTED) return@withContext emptyList()
        val snippets = settings.current().storeMessageSnippets
        val zone = clock.zone()
        val title = context.getString(R.string.sms_thread)
        val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.THREAD_ID, Telephony.Sms.BODY)
        val selection = "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} < ? AND ${Telephony.Sms.TYPE} IN (?, ?)"
        val args = arrayOf(
            range.startMs.toString(), range.endMs.toString(),
            Telephony.Sms.MESSAGE_TYPE_INBOX.toString(), Telephony.Sms.MESSAGE_TYPE_SENT.toString(),
        )
        val out = mutableListOf<RawSignal>()
        try {
            context.contentResolver.query(Telephony.Sms.CONTENT_URI, projection, selection, args, null)?.use { c ->
                while (c.moveToNext()) {
                    val ms = c.getLong(1)
                    val sent = c.getInt(2) == Telephony.Sms.MESSAGE_TYPE_SENT
                    out += RawSignal(
                        sourceType = type, externalId = "sms:${c.getLong(0)}", kind = SignalKind.OBSERVED, startMs = ms,
                        zoneId = zone.id, timeSource = TimestampSource.SYSTEM_EVENT,
                        timeCandidates = listOf(TimeCandidate(ms, TimestampSource.SYSTEM_EVENT, "date")),
                        title = title,
                        text = if (snippets) c.getString(4)?.replace('\n', ' ')?.take(MAX_SNIPPET) else null,
                        metaJson = Meta.of("thread" to title, "threadId" to c.getLong(3), "direction" to if (sent) "out" else "in"),
                        provenance = Provenance.REAL,
                    )
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        }
        out
    }

    companion object {
        private const val MAX_SNIPPET = 80
    }
}
