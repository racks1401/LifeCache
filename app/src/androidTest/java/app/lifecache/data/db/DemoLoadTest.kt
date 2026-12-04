package app.lifecache.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lifecache.core.time.FixedClock
import app.lifecache.data.repo.DemoLoader
import app.lifecache.data.repo.Ingestor
import app.lifecache.data.repo.PipelineRepository
import app.lifecache.data.repo.ResourceEventText
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class DemoLoadTest {
    private lateinit var db: LifeCacheDatabase
    private lateinit var loader: DemoLoader

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LifeCacheDatabase::class.java).build()
        val zone = ZoneId.of("Asia/Kolkata")
        val clock = FixedClock(LocalDateTime.of(2026, 12, 3, 15, 0).atZone(zone).toInstant().toEpochMilli(), zone)
        loader = DemoLoader(db.signalDao(), db.placeDao(), db.ingestStateDao(), Ingestor(db.signalDao(), db.ingestStateDao(), clock), PipelineRepository(db, clock, PipelineConfig(), ResourceEventText(context)), clock)
    }

    @After fun tearDown() = db.close()

    @Test fun loadTwiceDoesNotDuplicateAndClearKeepsReal() = runTest {
        val dao = db.signalDao()
        dao.insertAll(
            listOf(
                SignalEntity(
                    sourceType = SourceType.PHOTO, externalId = "media:1", kind = SignalKind.OBSERVED, startMs = 1, endMs = null,
                    zoneId = "UTC", timeSource = TimestampSource.MEDIASTORE_TAKEN, timeCandidates = emptyList(), lat = null, lon = null,
                    accuracyM = null, title = "real", text = null, uri = null, metaJson = "{}", provenance = Provenance.REAL,
                    contentHash = null, ingestedAtMs = 0,
                ),
            ),
        )
        loader.load()
        val first = dao.countByProvenance(Provenance.DEMO)
        loader.load()
        assertEquals(first, dao.countByProvenance(Provenance.DEMO))
        assertTrue(first > 0)

        val counts = dao.countBySource(listOf(Provenance.DEMO)).first().associate { it.sourceType to it.count }
        assertEquals(SourceType.entries.toSet(), counts.filterValues { it > 0 }.keys)
        assertEquals(4, db.placeDao().observe(listOf(Provenance.DEMO)).first().size)

        loader.clear()
        assertEquals(0, dao.countByProvenance(Provenance.DEMO))
        assertEquals(1, dao.countByProvenance(Provenance.REAL))
        assertEquals(0, db.placeDao().observe(listOf(Provenance.DEMO)).first().size)
    }
}
