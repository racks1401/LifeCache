package app.lifecache.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.lifecache.R
import app.lifecache.core.logging.Logger
import app.lifecache.core.time.Clock
import app.lifecache.data.repo.IngestProgress
import app.lifecache.data.repo.Ingestor
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.data.source.SourceRegistry
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.TimeRange
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.toList

@HiltWorker
class IngestWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val ingestor: Ingestor,
    private val registry: SourceRegistry,
    private val settings: SettingsRepository,
    private val scheduler: IngestScheduler,
    private val clock: Clock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val current = settings.current()
        // Nothing is read before onboarding, including right after everything was deleted.
        if (!current.onboardingDone) return Result.success()
        val sources = registry.real.values.filter { current.isEnabled(it.type) }
        val today = clock.now().atZone(clock.zone()).toLocalDate()
        val range = TimeRange.ofDays(today, DAYS, clock.zone())
        val results = ingestor.ingest(sources, range, Provenance.REAL).toList()
        val failed = results.count { it is IngestProgress.Failed }
        val summary = results.filterIsInstance<IngestProgress.Done>().joinToString { "${it.type}=${it.read}/${it.inserted}" }
        Logger.d("Ingest finished, read/inserted: $summary; $failed failed")
        scheduler.runPipeline()
        return Result.success()
    }

    // Only used for expedited work on Android 11 and older.
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.sync_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentTitle(applicationContext.getString(R.string.sync_notification_title))
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        const val DAYS = 14
        private const val CHANNEL_ID = "sync"
        private const val NOTIFICATION_ID = 1
    }
}
