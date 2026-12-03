package app.lifecache.data.repo

import app.lifecache.core.time.Clock
import app.lifecache.data.db.IngestStateDao
import app.lifecache.data.db.IngestStateEntity
import app.lifecache.data.db.SignalDao
import app.lifecache.data.db.toEntity
import app.lifecache.data.source.SignalSource
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Instant

sealed interface IngestProgress {
    val type: SourceType

    data class Started(override val type: SourceType) : IngestProgress
    data class Done(override val type: SourceType, val read: Int, val inserted: Int) : IngestProgress
    data class Skipped(override val type: SourceType, val reason: String) : IngestProgress
    data class Failed(override val type: SourceType, val errorClass: String) : IngestProgress
}

/**
 * Reads each source and writes its signals in batches. Duplicates are dropped by the
 * unique index on (provenance, sourceType, externalId). Each source fails on its own:
 * an exception is reported as [IngestProgress.Failed] and the next source still runs.
 */
class Ingestor(
    private val signalDao: SignalDao,
    private val ingestStateDao: IngestStateDao,
    private val clock: Clock,
    private val batchSize: Int = BATCH_SIZE,
) {
    fun ingest(sources: List<SignalSource>, range: TimeRange, provenance: Provenance): Flow<IngestProgress> = flow {
        for (source in sources) {
            emit(IngestProgress.Started(source.type))
            val result = try {
                ingestOne(source, range, provenance)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                IngestProgress.Failed(source.type, e.javaClass.simpleName)
            }
            emit(result)
        }
    }

    private suspend fun ingestOne(source: SignalSource, range: TimeRange, provenance: Provenance): IngestProgress {
        val state = ingestStateDao.get(source.type, provenance)
        val since = state?.lastSyncMs?.let(Instant::ofEpochMilli)
        val raw = source.read(range, since).filter { it.provenance == provenance }
        val now = clock.nowMs()
        var inserted = 0
        raw.chunked(batchSize).forEach { batch ->
            inserted += signalDao.insertAll(batch.map { it.toEntity(now) }).count { it != -1L }
        }
        ingestStateDao.put(IngestStateEntity(source.type, provenance, now, raw.size))
        return IngestProgress.Done(source.type, raw.size, inserted)
    }

    companion object {
        const val BATCH_SIZE = 200
    }
}
