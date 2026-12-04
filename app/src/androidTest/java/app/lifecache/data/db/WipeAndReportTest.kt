package app.lifecache.data.db

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lifecache.core.time.FixedClock
import app.lifecache.data.export.PdfExporter
import app.lifecache.data.repo.DataWiper
import app.lifecache.data.repo.DemoLoader
import app.lifecache.data.repo.Ingestor
import app.lifecache.data.repo.PipelineRepository
import app.lifecache.data.repo.ReconstructionRepository
import app.lifecache.data.repo.ResourceEventText
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.ui.reconstruction.ReportBuilder
import app.lifecache.ui.reconstruction.ReportHeadings
import app.lifecache.worker.IngestScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class WipeAndReportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val clock = FixedClock(LocalDateTime.of(2026, 12, 2, 10, 0).atZone(zone).toInstant().toEpochMilli(), zone)
    private lateinit var db: LifeCacheDatabase
    private lateinit var loader: DemoLoader
    private lateinit var repo: ReconstructionRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LifeCacheDatabase::class.java).build()
        val config = PipelineConfig()
        val pipeline = PipelineRepository(db, clock, config, ResourceEventText(context))
        loader = DemoLoader(db.signalDao(), db.placeDao(), db.ingestStateDao(), Ingestor(db.signalDao(), db.ingestStateDao(), clock), pipeline, clock)
        repo = ReconstructionRepository(db, pipeline, clock, config)
    }

    @After fun tearDown() = db.close()

    @Test fun deleteEverythingClearsDataSettingsAndCache() = runBlocking<Unit> {
        val settings = SettingsRepository(context)
        loader.load()
        settings.setOnboardingDone(true)
        settings.addRecentQuestion("last Thursday")
        val cached = File(context.cacheDir, "reports/x.pdf").apply { parentFile!!.mkdirs(); writeText("x") }

        DataWiper(context, db, settings, IngestScheduler(context)).deleteEverything()

        assertEquals(0, db.signalDao().countAll().first())
        assertTrue(db.eventDao().eventsForDay("2026-11-26", listOf(Provenance.DEMO)).first().isEmpty())
        assertTrue(db.placeDao().observe(listOf(Provenance.DEMO)).first().isEmpty())
        val after = settings.current()
        assertFalse(after.onboardingDone)
        assertTrue(after.recentQuestions.isEmpty())
        assertFalse(cached.exists())
    }

    @Test fun heroDayExportsAsAReadablePdf() = runBlocking<Unit> {
        loader.load()
        val result = repo.observe(repo.parse("last Thursday"), DataMode.DEMO).first()
        val report = ReportBuilder.build(context, result, ReportHeadings("Thu 26 Nov", "10 moments", "Summary."), zone)
        PdfExporter(context).export(report)
        val file = File(context.cacheDir, "${PdfExporter.DIR}/${PdfExporter.FILE_NAME}")
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use {
            assertTrue(it.pageCount >= 2)
            Log.i("LifeCachePerf", "pdf pages=${it.pageCount} bytes=${file.length()}")
        }
    }

    @Test fun graphAndQueryAreQuickEnough() = runBlocking<Unit> {
        loader.load()
        var start = System.nanoTime()
        val query = repo.parse("What happened during my college presentation last Thursday?")
        repo.observe(query, DataMode.DEMO).first()
        val queryMs = (System.nanoTime() - start) / 1_000_000
        start = System.nanoTime()
        val graph = repo.graph(query, DataMode.DEMO).first()
        val graphMs = (System.nanoTime() - start) / 1_000_000
        Log.i("LifeCachePerf", "query=${queryMs}ms graph=${graphMs}ms nodes=${graph.nodes.size} edges=${graph.edges.size}")
        assertTrue("query took $queryMs ms", queryMs < 1_000)
        assertTrue(graph.nodes.size in 15..150)
    }
}
