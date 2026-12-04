package app.lifecache.data.repo

import app.cash.turbine.test
import app.lifecache.core.time.FixedClock
import app.lifecache.data.db.Bounds
import app.lifecache.data.db.CachedText
import app.lifecache.data.db.DaySourceCount
import app.lifecache.data.db.IngestStateDao
import app.lifecache.data.db.IngestStateEntity
import app.lifecache.data.db.SignalDao
import app.lifecache.data.db.SignalEntity
import app.lifecache.data.db.SourceCount
import app.lifecache.data.source.SignalSource
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

private class FakeSignalDao : SignalDao {
    val rows = mutableListOf<SignalEntity>()
    val batchSizes = mutableListOf<Int>()

    override suspend fun insertAll(signals: List<SignalEntity>): List<Long> {
        batchSizes += signals.size
        return signals.map { s ->
            if (rows.any { it.provenance == s.provenance && it.sourceType == s.sourceType && it.externalId == s.externalId }) {
                -1L
            } else {
                rows += s.copy(id = rows.size + 1L)
                rows.size.toLong()
            }
        }
    }

    override fun countBySource(provenances: List<Provenance>): Flow<List<SourceCount>> = flowOf(emptyList())
    override fun countBySourceSince(provenances: List<Provenance>, sinceMs: Long): Flow<List<SourceCount>> = flowOf(emptyList())
    override suspend fun countByProvenance(provenance: Provenance) = rows.count { it.provenance == provenance }
    override fun countAll(): Flow<Int> = flowOf(rows.size)
    override fun signalsInRange(provenances: List<Provenance>, startMs: Long, endMs: Long): Flow<List<SignalEntity>> = flowOf(emptyList())
    override fun daySourceRows(provenances: List<Provenance>, startMs: Long, endMs: Long): Flow<List<DaySourceCount>> = flowOf(emptyList())
    override suspend fun signalsBetween(provenances: List<Provenance>, startMs: Long, endMs: Long): List<SignalEntity> = emptyList()
    override suspend fun bounds(provenances: List<Provenance>) = Bounds(null, null)
    override suspend fun searchEventIds(query: String, provenance: Provenance, dayKeys: List<String>): List<Long> = emptyList()
    override fun signalsForEvent(eventId: Long): Flow<List<SignalEntity>> = flowOf(emptyList())
    override suspend fun documentsAmong(ids: List<Long>) = emptyList<app.lifecache.data.db.DocumentTitle>()
    override fun byIds(ids: List<Long>): Flow<List<SignalEntity>> = flowOf(emptyList())
    override suspend fun cachedText(provenance: Provenance, sourceType: SourceType, externalId: String): CachedText? = null
    override suspend fun search(query: String, provenances: List<Provenance>): List<SignalEntity> = emptyList()
    override suspend fun clearByProvenance(provenance: Provenance): Int {
        val n = rows.count { it.provenance == provenance }
        rows.removeAll { it.provenance == provenance }
        return n
    }
    override suspend fun clearAll() = rows.clear()
}

private class FakeStateDao : IngestStateDao {
    val states = mutableMapOf<Pair<SourceType, Provenance>, IngestStateEntity>()
    override suspend fun get(sourceType: SourceType, provenance: Provenance) = states[sourceType to provenance]
    override suspend fun put(state: IngestStateEntity) {
        states[state.sourceType to state.provenance] = state
    }
    override fun observe(provenances: List<Provenance>): Flow<List<IngestStateEntity>> = flowOf(states.values.toList())
    override suspend fun clearByProvenance(provenance: Provenance) {
        states.keys.removeAll { it.second == provenance }
    }
}

private class ListSource(override val type: SourceType, private val signals: List<RawSignal>) : SignalSource {
    override val requiredPermissions = emptyList<String>()
    var lastSince: Instant? = null
    override suspend fun availability() = SourceAvailability.GRANTED
    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> {
        lastSince = since
        return signals
    }
}

private class BrokenSource(override val type: SourceType) : SignalSource {
    override val requiredPermissions = emptyList<String>()
    override suspend fun availability() = SourceAvailability.GRANTED
    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> = throw IOException("boom")
}

class IngestorTest {
    private val clock = FixedClock(1_000_000L, ZoneId.of("UTC"))
    private val range = TimeRange(0, 10_000_000)

    private fun raw(type: SourceType, n: Int, provenance: Provenance = Provenance.REAL) = (0 until n).map {
        RawSignal(
            sourceType = type, externalId = "x$it", kind = SignalKind.OBSERVED, startMs = it * 1000L,
            zoneId = "UTC", timeSource = TimestampSource.SYSTEM_EVENT, title = "t$it", provenance = provenance,
        )
    }

    @Test fun sameBatchTwiceKeepsCount() = runTest {
        val dao = FakeSignalDao()
        val ingestor = Ingestor(dao, FakeStateDao(), clock)
        val source = ListSource(SourceType.PHOTO, raw(SourceType.PHOTO, 450))

        val first = ingestor.ingest(listOf(source), range, Provenance.REAL).toList()
        assertEquals(IngestProgress.Done(SourceType.PHOTO, 450, 450), first.last())
        assertEquals(listOf(200, 200, 50), dao.batchSizes)

        val second = ingestor.ingest(listOf(source), range, Provenance.REAL).toList()
        assertEquals(IngestProgress.Done(SourceType.PHOTO, 450, 0), second.last())
        assertEquals(450, dao.rows.size)
        assertEquals(Instant.ofEpochMilli(clock.nowMs()), source.lastSince)
    }

    @Test fun failingSourceDoesNotStopOthers() = runTest {
        val dao = FakeSignalDao()
        val state = FakeStateDao()
        val ingestor = Ingestor(dao, state, clock)
        val sources = listOf(
            ListSource(SourceType.PHOTO, raw(SourceType.PHOTO, 3)),
            BrokenSource(SourceType.CALENDAR),
            ListSource(SourceType.DOCUMENT, raw(SourceType.DOCUMENT, 2)),
        )
        ingestor.ingest(sources, range, Provenance.REAL).test {
            assertEquals(IngestProgress.Started(SourceType.PHOTO), awaitItem())
            assertEquals(IngestProgress.Done(SourceType.PHOTO, 3, 3), awaitItem())
            assertEquals(IngestProgress.Started(SourceType.CALENDAR), awaitItem())
            assertEquals(IngestProgress.Failed(SourceType.CALENDAR, "IOException"), awaitItem())
            assertEquals(IngestProgress.Started(SourceType.DOCUMENT), awaitItem())
            assertEquals(IngestProgress.Done(SourceType.DOCUMENT, 2, 2), awaitItem())
            awaitComplete()
        }
        assertEquals(5, dao.rows.size)
        assertTrue((SourceType.CALENDAR to Provenance.REAL) !in state.states)
        assertEquals(3, state.states.getValue(SourceType.PHOTO to Provenance.REAL).lastCount)
    }

    @Test fun signalsOfOtherProvenanceAreIgnored() = runTest {
        val dao = FakeSignalDao()
        val ingestor = Ingestor(dao, FakeStateDao(), clock)
        val mixed = raw(SourceType.PHOTO, 2) + raw(SourceType.PHOTO, 2, Provenance.DEMO).map { it.copy(externalId = "d" + it.externalId) }
        ingestor.ingest(listOf(ListSource(SourceType.PHOTO, mixed)), range, Provenance.REAL).toList()
        assertTrue(dao.rows.all { it.provenance == Provenance.REAL })
        assertEquals(2, dao.rows.size)
    }
}
