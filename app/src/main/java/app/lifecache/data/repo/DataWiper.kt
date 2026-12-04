package app.lifecache.data.repo

import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import app.lifecache.data.db.LifeCacheDatabase
import app.lifecache.worker.IngestScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

// Removes everything the app has stored: database, settings, caches, folder grants and queued work.
class DataWiper @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: LifeCacheDatabase,
    private val settings: SettingsRepository,
    private val scheduler: IngestScheduler,
) {
    suspend fun deleteEverything() = withContext(Dispatchers.IO) {
        WorkManager.getInstance(context).cancelAllWork().result.get()
        db.clearAllTables()
        context.contentResolver.persistedUriPermissions.forEach { permission ->
            val flags = (if (permission.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                (if (permission.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            runCatching { context.contentResolver.releasePersistableUriPermission(permission.uri, flags) }
        }
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        // ML Kit keeps a small local queue of its own.
        context.databaseList().filter { it.startsWith("com.google.android.datatransport") }.forEach { context.deleteDatabase(it) }
        settings.clear()
        scheduler.schedulePeriodic()
    }
}
