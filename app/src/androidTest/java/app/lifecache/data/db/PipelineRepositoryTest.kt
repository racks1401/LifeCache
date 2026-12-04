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
import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.pipeline.contradictionKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class PipelineRepositoryTest {
    private lateinit var db: LifeCacheDatabase
    private lateinit var loader: DemoLoader
    private lateinit var pipeline: PipelineRepository
    private val hero = "2026-11-26"

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LifeCacheDatabase::class.java).build()
        val zone = ZoneId.of("Asia/Kolkata")
        val clock = FixedClock(LocalDateTime.of(2026, 12, 2, 10, 0).atZone(zone).toInstant().toEpochMilli(), zone)
        pipeline = PipelineRepository(db, clock, PipelineConfig(), ResourceEventText(context))
        loader = DemoLoader(db.signalDao(), db.placeDao(), db.ingestStateDao(), Ingestor(db.signalDao(), db.ingestStateDao(), clock), pipeline, clock)
    }

    @After fun tearDown() = db.close()

    @Test fun demoLoadBuildsTheHeroDay() = runTest {
        loader.load()
        val events = db.eventDao().eventsForDay(hero, listOf(Provenance.DEMO)).first()
        val labels = events.map { it.label }
        assertTrue(labels.toString(), "Stay at Seminar Hall" in labels)
        assertTrue(labels.toString(), "Shared document Presentation_final.pdf in Project Group" in labels)
        val hall = events.single { it.label == "Stay at Seminar Hall" }
        assertTrue(events.filter { it.parentId == hall.id }.size >= 6)
        val conflicts = db.contradictionDao().forDay(hero, Provenance.DEMO).first()
        assertEquals(
            setOf(ContradictionType.TIMESTAMP_CONFLICT, ContradictionType.LOCATION_OUTLIER, ContradictionType.PLAN_VS_OBSERVED),
            conflicts.map { it.type }.toSet(),
        )
        assertEquals(Resolution.PENDING, conflicts.single { it.type == ContradictionType.PLAN_VS_OBSERVED }.resolution)
        assertTrue(labels.toString(), "Likely: Project Presentation" in labels)
        assertTrue(db.edgeDao().fromDay(hero, Provenance.DEMO).isNotEmpty())
        assertTrue(conflicts.single { it.type == ContradictionType.TIMESTAMP_CONFLICT }.note.contains("+5h30"))
        assertTrue(db.eventDao().sourcesForDay(hero, Provenance.DEMO).first().isNotEmpty())
    }

    @Test fun secondRunDoesNoWorkAndRenameSurvives() = runTest {
        loader.load()
        assertFalse(pipeline.run(DataMode.DEMO).didWork)

        val hall = db.placeDao().all(Provenance.DEMO).single { it.label == "Seminar Hall" }
        pipeline.renamePlace(hall.id, "Main Hall")
        val trace = pipeline.run(DataMode.DEMO)
        assertTrue(trace.didWork)
        val after = db.placeDao().all(Provenance.DEMO).single { it.id == hall.id }
        assertEquals("Main Hall", after.label)
        assertEquals(LabelSource.USER, after.labelSource)
        val labels = db.eventDao().eventsForDay(hero, listOf(Provenance.DEMO)).first().map { it.label }
        assertTrue(labels.toString(), "Stay at Main Hall" in labels)
        assertTrue(labels.none { it == "Stay at Seminar Hall" })
    }

    @Test fun rerunReplacesOnlyDerivedRows() = runTest {
        loader.load()
        val signals = db.signalDao().countByProvenance(Provenance.DEMO)
        val before = db.eventDao().eventsForDay(hero, listOf(Provenance.DEMO)).first().size
        db.pipelineDayDao().clearByProvenance(Provenance.DEMO)
        pipeline.run(DataMode.DEMO)
        assertEquals(signals, db.signalDao().countByProvenance(Provenance.DEMO))
        assertEquals(before, db.eventDao().eventsForDay(hero, listOf(Provenance.DEMO)).first().size)
        assertEquals(3, db.contradictionDao().forDay(hero, Provenance.DEMO).first().size)
    }

    @Test fun feedbackSurvivesRerunsAndFullRebuilds() = runTest {
        loader.load()
        val plan = db.contradictionDao().forDay(hero, Provenance.DEMO).first().single { it.type == ContradictionType.PLAN_VS_OBSERVED }
        val key = contradictionKey(plan.type.name, plan.signalIdA, plan.signalIdB)
        pipeline.feedback(DataMode.DEMO, key, Feedback.TRUST_B, contradictionId = plan.id)
        val walk = db.eventDao().eventsForDay(hero, listOf(Provenance.DEMO)).first().single { it.ruleId == InferenceRule.R3_TRANSIT }
        pipeline.feedback(DataMode.DEMO, walk.eventKey, Feedback.REJECT)
        db.pipelineDayDao().clearByProvenance(Provenance.DEMO)
        assertTrue(pipeline.run(DataMode.DEMO).didWork)
        val after = db.contradictionDao().forDay(hero, Provenance.DEMO).first().single { it.type == ContradictionType.PLAN_VS_OBSERVED }
        assertEquals(Resolution.USER_TRUSTED_B, after.resolution)
        val events = db.eventDao().eventsForDay(hero, listOf(Provenance.DEMO)).first()
        assertTrue(events.single { it.eventKey == walk.eventKey }.hidden)
    }
}
