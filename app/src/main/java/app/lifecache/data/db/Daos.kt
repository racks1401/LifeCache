package app.lifecache.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.SourceType
import kotlinx.coroutines.flow.Flow

data class SourceCount(val sourceType: SourceType, val count: Int)

data class DaySourceCount(val startMs: Long, val sourceType: SourceType)

data class CachedText(val text: String?, val metaJson: String, val contentHash: String?)

@Dao
interface SignalDao {
    /** Returns the row id per item, or -1 where the unique index already had it. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(signals: List<SignalEntity>): List<Long>

    @Query("SELECT sourceType, COUNT(*) AS count FROM signals WHERE provenance IN (:provenances) GROUP BY sourceType")
    fun countBySource(provenances: List<Provenance>): Flow<List<SourceCount>>

    @Query(
        "SELECT sourceType, COUNT(*) AS count FROM signals " +
            "WHERE provenance IN (:provenances) AND startMs >= :sinceMs GROUP BY sourceType",
    )
    fun countBySourceSince(provenances: List<Provenance>, sinceMs: Long): Flow<List<SourceCount>>

    @Query("SELECT COUNT(*) FROM signals WHERE provenance = :provenance")
    suspend fun countByProvenance(provenance: Provenance): Int

    @Query("SELECT COUNT(*) FROM signals")
    fun countAll(): Flow<Int>

    @Query(
        "SELECT * FROM signals WHERE provenance IN (:provenances) AND startMs >= :startMs AND startMs < :endMs " +
            "ORDER BY startMs, id",
    )
    fun signalsInRange(provenances: List<Provenance>, startMs: Long, endMs: Long): Flow<List<SignalEntity>>

    /** Lightweight rows for per-day, per-source density (grouped by local day in Kotlin). */
    @Query(
        "SELECT startMs, sourceType FROM signals WHERE provenance IN (:provenances) " +
            "AND startMs >= :startMs AND startMs < :endMs",
    )
    fun daySourceRows(provenances: List<Provenance>, startMs: Long, endMs: Long): Flow<List<DaySourceCount>>

    @Query(
        "SELECT text, metaJson, contentHash FROM signals WHERE provenance = :provenance AND sourceType = :sourceType " +
            "AND externalId = :externalId LIMIT 1",
    )
    suspend fun cachedText(provenance: Provenance, sourceType: SourceType, externalId: String): CachedText?

    @Query(
        "SELECT signals.* FROM signals JOIN signal_fts ON signals.id = signal_fts.rowid " +
            "WHERE signal_fts MATCH :query AND signals.provenance IN (:provenances)",
    )
    suspend fun search(query: String, provenances: List<Provenance>): List<SignalEntity>

    @Query("DELETE FROM signals WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance): Int

    @Query("DELETE FROM signals")
    suspend fun clearAll()
}

@Dao
interface IngestStateDao {
    @Query("SELECT * FROM ingest_state WHERE sourceType = :sourceType AND provenance = :provenance")
    suspend fun get(sourceType: SourceType, provenance: Provenance): IngestStateEntity?

    @Upsert
    suspend fun put(state: IngestStateEntity)

    @Query("SELECT * FROM ingest_state WHERE provenance IN (:provenances)")
    fun observe(provenances: List<Provenance>): Flow<List<IngestStateEntity>>

    @Query("DELETE FROM ingest_state WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance)
}

@Dao
interface PlaceDao {
    @Insert
    suspend fun insertAll(places: List<PlaceEntity>): List<Long>

    @Query("SELECT * FROM places WHERE provenance IN (:provenances) ORDER BY label")
    fun observe(provenances: List<Provenance>): Flow<List<PlaceEntity>>

    @Query("DELETE FROM places WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance)
}

@Dao
interface EventDao {
    @Insert
    suspend fun insertAll(events: List<EventEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(links: List<EventSignalEntity>)

    @Query("SELECT * FROM events WHERE dayKey = :dayKey AND provenance IN (:provenances) ORDER BY startMs")
    fun eventsForDay(dayKey: String, provenances: List<Provenance>): Flow<List<EventEntity>>

    @Query("DELETE FROM events WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance)
}

@Dao
interface ContradictionDao {
    @Insert
    suspend fun insertAll(items: List<ContradictionEntity>): List<Long>

    @Query("SELECT * FROM contradictions")
    fun observeAll(): Flow<List<ContradictionEntity>>
}

@Dao
interface EdgeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(edges: List<EdgeEntity>)
}

@Dao
interface FeedbackDao {
    @Insert
    suspend fun insert(entry: FeedbackEntity): Long

    @Query("SELECT * FROM feedback ORDER BY createdAtMs")
    fun observeAll(): Flow<List<FeedbackEntity>>
}
