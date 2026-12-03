package app.lifecache.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SignalDaoTest {
    private lateinit var db: LifeCacheDatabase
    private lateinit var dao: SignalDao
    private lateinit var state: IngestStateDao

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LifeCacheDatabase::class.java).build()
        dao = db.signalDao()
        state = db.ingestStateDao()
    }

    @After fun tearDown() = db.close()

    private fun signal(
        id: String,
        type: SourceType = SourceType.PHOTO,
        provenance: Provenance = Provenance.REAL,
        start: Long = 1_000L,
        text: String? = null,
    ) = SignalEntity(
        sourceType = type, externalId = id, kind = SignalKind.OBSERVED, startMs = start, endMs = null, zoneId = "UTC",
        timeSource = TimestampSource.MEDIASTORE_TAKEN,
        timeCandidates = listOf(TimeCandidate(start, TimestampSource.MEDIASTORE_TAKEN), TimeCandidate(start - 5, TimestampSource.FILE_MTIME, "date_added")),
        lat = null, lon = null, accuracyM = null, title = "title $id", text = text, uri = null, metaJson = """{"size":"10"}""",
        provenance = provenance, contentHash = null, ingestedAtMs = 0L,
    )

    @Test fun insertIgnoresDuplicatesByUniqueIndex() = runTest {
        val first = dao.insertAll(listOf(signal("a"), signal("b")))
        assertEquals(2, first.count { it != -1L })
        val second = dao.insertAll(listOf(signal("a"), signal("c")))
        assertEquals(listOf(-1L), second.filter { it == -1L })
        assertEquals(3, dao.countByProvenance(Provenance.REAL))
        // Same externalId under another provenance or type is a different row.
        dao.insertAll(listOf(signal("a", provenance = Provenance.DEMO), signal("a", type = SourceType.SCREENSHOT)))
        assertEquals(5, dao.countAll().first())
    }

    @Test fun countsBySourceAndSince() = runTest {
        dao.insertAll(
            listOf(
                signal("p1", start = 100), signal("p2", start = 5_000),
                signal("c1", type = SourceType.CALENDAR, start = 6_000),
                signal("d1", provenance = Provenance.DEMO),
            ),
        )
        val all = dao.countBySource(listOf(Provenance.REAL)).first().associate { it.sourceType to it.count }
        assertEquals(mapOf(SourceType.PHOTO to 2, SourceType.CALENDAR to 1), all)
        val recent = dao.countBySourceSince(listOf(Provenance.REAL), 1_000).first().associate { it.sourceType to it.count }
        assertEquals(mapOf(SourceType.PHOTO to 1, SourceType.CALENDAR to 1), recent)
    }

    @Test fun rangeQueryAndDayRows() = runTest {
        dao.insertAll(listOf(signal("a", start = 10), signal("b", start = 20), signal("c", start = 30)))
        val inRange = dao.signalsInRange(listOf(Provenance.REAL), 10, 30).first()
        assertEquals(listOf("a", "b"), inRange.map { it.externalId })
        assertEquals(2, inRange[0].timeCandidates.size)
        assertEquals("date_added", inRange[0].timeCandidates[1].label)
        assertEquals(3, dao.daySourceRows(listOf(Provenance.REAL), 0, 100).first().size)
    }

    @Test fun flowsUpdateLive() = runTest {
        dao.countAll().test {
            assertEquals(0, awaitItem())
            dao.insertAll(listOf(signal("a")))
            assertEquals(1, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun clearDemoLeavesRealRows() = runTest {
        dao.insertAll(listOf(signal("r1"), signal("d1", provenance = Provenance.DEMO), signal("d2", provenance = Provenance.DEMO)))
        assertEquals(2, dao.clearByProvenance(Provenance.DEMO))
        assertEquals(1, dao.countByProvenance(Provenance.REAL))
        assertEquals(0, dao.countByProvenance(Provenance.DEMO))
    }

    @Test fun fullTextSearch() = runTest {
        dao.insertAll(listOf(signal("s1", text = "Project Presentation - Final Review"), signal("s2", text = "lunch")))
        assertEquals(listOf("s1"), dao.search("presentation", listOf(Provenance.REAL)).map { it.externalId })
        assertEquals(emptyList<String>(), dao.search("presentation", listOf(Provenance.DEMO)).map { it.externalId })
    }

    @Test fun cachedText() = runTest {
        dao.insertAll(listOf(signal("s1", type = SourceType.SCREENSHOT, text = "ocr")))
        val hit = dao.cachedText(Provenance.REAL, SourceType.SCREENSHOT, "s1")
        assertEquals("ocr", hit?.text)
        assertNull(dao.cachedText(Provenance.REAL, SourceType.SCREENSHOT, "nope"))
    }

    @Test fun ingestStateGetPut() = runTest {
        assertNull(state.get(SourceType.PHOTO, Provenance.REAL))
        state.put(IngestStateEntity(SourceType.PHOTO, Provenance.REAL, 10, 3))
        state.put(IngestStateEntity(SourceType.PHOTO, Provenance.REAL, 20, 4))
        assertEquals(IngestStateEntity(SourceType.PHOTO, Provenance.REAL, 20, 4), state.get(SourceType.PHOTO, Provenance.REAL))
        state.clearByProvenance(Provenance.REAL)
        assertNull(state.get(SourceType.PHOTO, Provenance.REAL))
    }

    @Test fun placesByProvenance() = runTest {
        val places = db.placeDao()
        places.insertAll(
            listOf(
                PlaceEntity(label = "Hostel", centerLat = 1.0, centerLon = 2.0, radiusM = 80.0, visitCount = 0, labelSource = LabelSource.USER, provenance = Provenance.DEMO),
                PlaceEntity(label = "Home", centerLat = 1.0, centerLon = 2.0, radiusM = 80.0, visitCount = 3, labelSource = LabelSource.AUTO, provenance = Provenance.REAL),
            ),
        )
        places.clearByProvenance(Provenance.DEMO)
        assertEquals(listOf("Home"), places.observe(listOf(Provenance.REAL, Provenance.DEMO)).first().map { it.label })
    }
}
