package app.lifecache.data.source

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import app.lifecache.core.time.Clock
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.AppCategorizer
import app.lifecache.domain.util.Meta
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject

/**
 * Foreground app sessions from UsageStatsManager. Android keeps only about a week
 * of events, so the periodic worker snapshots them into Room.
 */
class UsageSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) : SignalSource {
    override val type = SourceType.APP_ACTIVITY

    /** Special access, granted in system settings rather than through a runtime dialog. */
    override val requiredPermissions: List<String> = emptyList()

    override suspend fun availability(): SourceAvailability =
        if (hasUsageAccess(context)) SourceAvailability.GRANTED else SourceAvailability.DENIED

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = withContext(Dispatchers.IO) {
        if (!hasUsageAccess(context)) return@withContext emptyList()
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return@withContext emptyList()
        val ignored = ignoredPackages()
        val zone = clock.zone()
        val events = manager.queryEvents(range.startMs, range.endMs)
        val open = HashMap<String, Long>()
        val out = mutableListOf<RawSignal>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            if (pkg in ignored) continue
            when (event.eventType) {
                RESUMED -> open.putIfAbsent(pkg, event.timeStamp)
                PAUSED -> open.remove(pkg)?.let { start ->
                    if (event.timeStamp - start >= MIN_SESSION_MS) out += session(pkg, start, event.timeStamp, zone.id)
                }
            }
        }
        out
    }

    private fun session(pkg: String, start: Long, end: Long, zoneId: String): RawSignal {
        val info = try {
            context.packageManager.getApplicationInfo(pkg, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        val label = info?.let { context.packageManager.getApplicationLabel(it).toString() } ?: pkg
        val platformCategory = info?.category
        val category = AppCategorizer.categorize(pkg, platformCategory?.takeIf { it != ApplicationInfo.CATEGORY_UNDEFINED })
        return RawSignal(
            sourceType = type, externalId = "usage:$pkg:$start", kind = SignalKind.OBSERVED,
            startMs = start, endMs = end, zoneId = zoneId, timeSource = TimestampSource.SYSTEM_EVENT,
            timeCandidates = listOf(TimeCandidate(start, TimestampSource.SYSTEM_EVENT, "resumed")),
            title = label, metaJson = Meta.of("package" to pkg, "category" to category.name),
            provenance = Provenance.REAL,
        )
    }

    private fun ignoredPackages(): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = context.packageManager.queryIntentActivities(home, 0).mapNotNull { it.activityInfo?.packageName }
        return (launchers + context.packageName + SYSTEM_UI).toSet()
    }

    companion object {
        private const val MIN_SESSION_MS = 20_000L
        private const val SYSTEM_UI = "com.android.systemui"

        // ACTIVITY_RESUMED / ACTIVITY_PAUSED share values with the older MOVE_TO_FOREGROUND / BACKGROUND.
        private const val RESUMED = 1
        private const val PAUSED = 2

        fun hasUsageAccess(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
