package app.lifecache.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.SourceType
import kotlinx.coroutines.flow.Flow

data class SourceCount(val sourceType: SourceType, val count: Int)

data class DaySourceCount(val startMs: Long, val sourceType: SourceType)

data class CachedText(val text: String?, val metaJson: String, val contentHash: String?)

data class Bounds(val minMs: Long?, val maxMs: Long?)

data class EventSourceRow(val eventId: Long, val sourceType: SourceType)

data class DocumentTitle(val id: Long, val title: String)

data class EventSignalRow(val eventId: Long, val signalId: Long)

@Dao
interface SignalDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    // -1 for rows the unique index already had.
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
    @Query(
        "SELECT * FROM signals WHERE provenance IN (:provenances) AND startMs < :endMs " +
            "AND COALESCE(endMs, startMs) >= :startMs ORDER BY startMs, id",
    )
    suspend fun signalsBetween(provenances: List<Provenance>, startMs: Long, endMs: Long): List<SignalEntity>

    @Query("SELECT MIN(startMs) AS minMs, MAX(startMs) AS maxMs FROM signals WHERE provenance IN (:provenances)")
    suspend fun bounds(provenances: List<Provenance>): Bounds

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
    @Query(
        "SELECT DISTINCT es.eventId FROM signals JOIN signal_fts ON signals.id = signal_fts.rowid " +
            "JOIN event_signals es ON es.signalId = signals.id JOIN events e ON e.id = es.eventId " +
            "WHERE signal_fts MATCH :query AND e.provenance = :provenance AND e.dayKey IN (:dayKeys)",
    )
    suspend fun searchEventIds(query: String, provenance: Provenance, dayKeys: List<String>): List<Long>

    @Query(
        "SELECT s.* FROM signals s JOIN event_signals es ON es.signalId = s.id WHERE es.eventId = :eventId ORDER BY s.startMs, s.id",
    )
    fun signalsForEvent(eventId: Long): Flow<List<SignalEntity>>

    @Query("SELECT id, title FROM signals WHERE sourceType = 'DOCUMENT' AND id IN (:ids)")
    suspend fun documentsAmong(ids: List<Long>): List<DocumentTitle>

    @Query("SELECT * FROM signals WHERE id IN (:ids) ORDER BY startMs, id")
    fun byIds(ids: List<Long>): Flow<List<SignalEntity>>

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

    @Insert
    suspend fun insert(place: PlaceEntity): Long

    @Update
    suspend fun update(place: PlaceEntity)

    @Query("SELECT * FROM places WHERE provenance = :provenance ORDER BY id")
    suspend fun all(provenance: Provenance): List<PlaceEntity>

    @Query("DELETE FROM places WHERE provenance = :provenance AND labelSource = 'AUTO'")
    suspend fun deleteAuto(provenance: Provenance)

    @Query("UPDATE places SET label = :label, labelSource = 'USER' WHERE id = :id")
    suspend fun rename(id: Long, label: String)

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

    @Query(
        "SELECT DISTINCT es.eventId AS eventId, s.sourceType AS sourceType FROM event_signals es " +
            "JOIN signals s ON s.id = es.signalId JOIN events e ON e.id = es.eventId " +
            "WHERE e.dayKey = :dayKey AND e.provenance = :provenance",
    )
    fun sourcesForDay(dayKey: String, provenance: Provenance): Flow<List<EventSourceRow>>

    @Query(
        "DELETE FROM event_signals WHERE eventId IN " +
            "(SELECT id FROM events WHERE dayKey = :dayKey AND provenance = :provenance)",
    )
    suspend fun unlinkDay(dayKey: String, provenance: Provenance)

    @Query("DELETE FROM events WHERE dayKey = :dayKey AND provenance = :provenance")
    suspend fun deleteDay(dayKey: String, provenance: Provenance)

    @Query("SELECT * FROM events WHERE dayKey IN (:dayKeys) AND provenance = :provenance ORDER BY startMs, id")
    fun eventsForDays(dayKeys: List<String>, provenance: Provenance): Flow<List<EventEntity>>

    @Query(
        "SELECT DISTINCT es.eventId AS eventId, s.sourceType AS sourceType FROM event_signals es " +
            "JOIN signals s ON s.id = es.signalId JOIN events e ON e.id = es.eventId " +
            "WHERE e.dayKey IN (:dayKeys) AND e.provenance = :provenance",
    )
    fun sourcesForDays(dayKeys: List<String>, provenance: Provenance): Flow<List<EventSourceRow>>

    @Query(
        "SELECT events.id FROM events JOIN event_fts ON events.rowid = event_fts.rowid " +
            "WHERE event_fts MATCH :query AND events.provenance = :provenance AND events.dayKey IN (:dayKeys)",
    )
    suspend fun searchLabels(query: String, provenance: Provenance, dayKeys: List<String>): List<Long>

    @Query("SELECT * FROM events WHERE id = :id")
    fun byId(id: Long): Flow<EventEntity?>

    @Query("SELECT * FROM events WHERE eventKey = :key AND dayKey = :dayKey AND provenance = :provenance LIMIT 1")
    fun byKey(key: String, dayKey: String, provenance: Provenance): Flow<EventEntity?>

    @Query("SELECT * FROM events WHERE id IN (:ids)")
    fun byIds(ids: List<Long>): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun get(id: Long): EventEntity?

    @Query("UPDATE events SET hidden = 1 WHERE eventKey = :key AND provenance = :provenance")
    suspend fun hide(key: String, provenance: Provenance)

    @Query(
        "UPDATE events SET evidenceClass = 'DIRECT', userConfirmed = 1, confidence = :confidence " +
            "WHERE eventKey = :key AND provenance = :provenance",
    )
    suspend fun confirm(key: String, provenance: Provenance, confidence: Double)

    @Query("UPDATE events SET label = :label WHERE eventKey = :key AND provenance = :provenance")
    suspend fun rename(key: String, provenance: Provenance, label: String)

    @Query("DELETE FROM event_signals WHERE eventId IN (SELECT id FROM events WHERE provenance = :provenance)")
    suspend fun unlinkByProvenance(provenance: Provenance)

    @Query("DELETE FROM events WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance)
}

@Dao
interface ContradictionDao {
    @Insert
    suspend fun insertAll(items: List<ContradictionEntity>): List<Long>
    @Query("SELECT * FROM contradictions")
    fun observeAll(): Flow<List<ContradictionEntity>>

    @Query("SELECT * FROM contradictions WHERE dayKey = :dayKey AND provenance = :provenance ORDER BY id")
    fun forDay(dayKey: String, provenance: Provenance): Flow<List<ContradictionEntity>>

    @Query("SELECT * FROM contradictions WHERE dayKey IN (:dayKeys) AND provenance = :provenance ORDER BY id")
    fun forDays(dayKeys: List<String>, provenance: Provenance): Flow<List<ContradictionEntity>>

    @Query("SELECT * FROM contradictions WHERE eventId = :eventId OR signalIdA IN (:signalIds) OR signalIdB IN (:signalIds) ORDER BY id")
    fun touching(eventId: Long, signalIds: List<Long>): Flow<List<ContradictionEntity>>

    @Query("UPDATE contradictions SET resolution = :resolution WHERE id = :id")
    suspend fun resolve(id: Long, resolution: Resolution)

    @Query("DELETE FROM contradictions WHERE dayKey = :dayKey AND provenance = :provenance")
    suspend fun deleteDay(dayKey: String, provenance: Provenance)

    @Query("DELETE FROM contradictions WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance)
}

@Dao
interface EdgeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(edges: List<EdgeEntity>)

    @Query("DELETE FROM edges WHERE dayKey = :dayKey AND provenance = :provenance")
    suspend fun deleteFromDay(dayKey: String, provenance: Provenance)

    @Query("SELECT * FROM edges WHERE dayKey = :dayKey AND provenance = :provenance")
    suspend fun fromDay(dayKey: String, provenance: Provenance): List<EdgeEntity>

    @Query("SELECT * FROM edges WHERE dayKey IN (:dayKeys) AND provenance = :provenance")
    fun forDays(dayKeys: List<String>, provenance: Provenance): Flow<List<EdgeEntity>>

    @Query("SELECT * FROM edges WHERE fromKind = 'EVENT' AND fromId = :eventId")
    fun from(eventId: Long): Flow<List<EdgeEntity>>

    @Query("DELETE FROM edges WHERE provenance = :provenance")
    suspend fun deleteFromProvenance(provenance: Provenance)
}

@Dao
interface PipelineDayDao {
    @Query("SELECT * FROM pipeline_days WHERE provenance = :provenance")
    suspend fun all(provenance: Provenance): List<PipelineDayEntity>

    @Upsert
    suspend fun put(day: PipelineDayEntity)

    @Query("DELETE FROM pipeline_days WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance)
}

@Dao
interface FeedbackDao {
    @Insert
    suspend fun insert(entry: FeedbackEntity): Long

    @Query("SELECT * FROM feedback ORDER BY createdAtMs")
    fun observeAll(): Flow<List<FeedbackEntity>>

    @Query("SELECT * FROM feedback WHERE provenance = :provenance ORDER BY createdAtMs, id")
    suspend fun all(provenance: Provenance): List<FeedbackEntity>

    @Query("DELETE FROM feedback WHERE provenance = :provenance")
    suspend fun clearByProvenance(provenance: Provenance)
}
