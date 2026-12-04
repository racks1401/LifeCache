package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.pipeline.Fixtures.at
import app.lifecache.domain.pipeline.Fixtures.hero
import app.lifecache.domain.synthetic.SyntheticGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HeroDayGoldenTest {
    private val world = SyntheticGenerator(26_11L, Fixtures.clock, Fixtures.zone).generate()
    private val signals = Fixtures.toSignals(world.signals)
    private val runner = PipelineRunner(Fixtures.clock, PipelineConfig(), PlainText) { 0L }
    private val range = TimeRange.ofDays(Fixtures.today, world.days.size, Fixtures.zone)

    private fun run(previous: Map<String, String> = emptyMap()) =
        runner.runForRange(range, PipelineInput(signals, Fixtures.demoPlaces(world), previous, Provenance.DEMO))

    private val output = run()
    private val day = output.days.single { it.dayKey == hero.toString() }
    private val top = day.events.filter { it.parentKey == null }

    private fun near(expected: Long, actual: Long) = abs(expected - actual) <= 60_000L

    private fun topAt(label: String, start: Long, end: Long? = null): DraftEvent {
        val e = top.firstOrNull { it.label == label && near(start, it.startMs) }
        assertNotNull("missing $label at $start; top level: ${top.map { it.label to it.startMs }}", e)
        if (end != null) assertTrue("$label ends ${e!!.endMs}, expected $end", near(end, e.endMs))
        return e!!
    }

    private fun childAt(parent: DraftEvent, label: String, start: Long): DraftEvent {
        val e = day.events.firstOrNull { it.parentKey == parent.key && it.label == label && near(start, it.startMs) }
        assertNotNull("missing child $label; children: ${day.events.filter { it.parentKey == parent.key }.map { it.label }}", e)
        return e!!
    }

    @Test fun heroDayMatchesTheGoldenTimeline() {
        assertEquals("2026-11-26", world.heroDay.toString())
        topAt("Stay at Hostel", at(hero, 0, 0), at(hero, 8, 41))
        topAt("Trip to Seminar Hall", at(hero, 8, 41), at(hero, 9, 12))
        val hall = topAt("Stay at Seminar Hall", at(hero, 9, 12), at(hero, 11, 15))
        val doc = childAt(hall, "Document saved: Presentation_final.pdf", at(hero, 9, 31))
        childAt(hall, "Opened Slides", at(hero, 9, 40))
        val shot = childAt(hall, "Screenshot", at(hero, 9, 44))
        childAt(hall, "Recorded audio (4 min 12 s)", at(hero, 10, 3))
        val photo = childAt(hall, "Photo captured", at(hero, 10, 21, 34))
        childAt(hall, "Shared document Presentation_final.pdf in Project Group", at(hero, 10, 45))
        topAt("Trip to Canteen", at(hero, 11, 15), at(hero, 11, 30))
        topAt("Stay at Canteen", at(hero, 11, 30), at(hero, 11, 52))
        val library = topAt("Photo captured", at(hero, 12, 0))
        topAt("Stay at Hostel", at(hero, 17, 20))

        assertEquals(1, shot.hiddenDuplicates)
        assertNull(library.parentKey)
        assertTrue("document confidence ${doc.confidence}", doc.confidence < 0.5)
        val r1 = childAt(hall, "Likely: Project Presentation", at(hero, 10, 0))
        assertEquals(EvidenceClass.INFERRED, r1.evidenceClass)
        assertEquals(0.70, r1.confidence, 1e-9)
        assertTrue(r1.endMs == at(hero, 10, 30))
        val walk = topAt("Likely walked to Library, about 5 min", at(hero, 11, 52), at(hero, 12, 0))
        assertEquals(EvidenceClass.INFERRED, walk.evidenceClass)
        assertEquals(0.60, walk.confidence, 1e-9)
        assertEquals(2, day.events.count { it.evidenceClass == EvidenceClass.INFERRED })
        assertTrue(day.events.none { it.evidenceClass == EvidenceClass.INFERRED && it.startMs >= at(hero, 12, 1) && it.startMs < at(hero, 17, 0) })
        assertFalse("no trip after the canteen", top.any { it.label.startsWith("Trip") && it.startMs >= at(hero, 11, 50) })
        assertNotNull(photo.key)
    }

    @Test fun photoTimeIsCorrectedAndOutlierDropped() {
        val timestamp = day.contradictions.filter { it.type == ContradictionType.TIMESTAMP_CONFLICT }
        assertEquals(1, timestamp.size)
        assertEquals(Resolution.AUTO, timestamp.single().resolution)
        assertTrue(timestamp.single().note, timestamp.single().note.contains("5h30"))
        val outlier = day.contradictions.filter { it.type == ContradictionType.LOCATION_OUTLIER }
        assertEquals(1, outlier.size)
        assertEquals(Resolution.AUTO, outlier.single().resolution)
        assertTrue(day.contradictions.none { it.type == ContradictionType.IMPOSSIBLE_TRAVEL })
        val outlierId = outlier.single().signalIdA
        assertTrue(day.events.none { outlierId in it.signalIds })
        val plan = day.contradictions.single { it.type == ContradictionType.PLAN_VS_OBSERVED }
        assertEquals(Resolution.PENDING, plan.resolution)
        assertEquals(0.6, plan.severity, 1e-9)
        assertEquals(3, day.contradictions.size)
    }

    @Test fun momentsAreNestedAndOrdered() {
        assertTrue(day.events.filter { it.kind == EventKind.MOMENT }.all { it.startMs >= at(hero, 0, 0) })
        assertEquals(day.events.sortedBy { it.startMs }.map { it.startMs }, day.events.map { it.startMs })
    }

    @Test fun deterministicAndIncremental() {
        val again = run()
        assertEquals(output.days, again.days)
        assertEquals(output.places, again.places)
        val hashes = output.days.associate { it.dayKey to it.hash }
        val third = run(hashes)
        assertFalse(third.trace.didWork)
        assertEquals(third.trace.daysTotal, third.trace.daysSkipped)
        assertTrue(third.days.isEmpty())
    }

    @Test fun studyDayPhotosDoNotFormAStay() {
        val wed = output.days.single { it.dayKey == hero.minusDays(1).toString() }
        assertTrue(wed.events.none { it.label == "Stay at Library" })
        val r2 = wed.events.single { it.label == "Likely stayed at Library" }
        assertEquals(EvidenceClass.INFERRED, r2.evidenceClass)
        assertEquals(0.45, r2.confidence, 1e-9)
        assertTrue(near(at(hero.minusDays(1), 14, 0), r2.startMs) && near(at(hero.minusDays(1), 14, 50), r2.endMs))
    }

    @Test fun inferredNeverAboveCap() {
        assertTrue(output.days.flatMap { it.events }.filter { it.evidenceClass == EvidenceClass.INFERRED }.all { it.confidence <= 0.70 })
    }

    @Test fun hallStayIsPenalisedByThePendingPlanConflict() {
        val hall = top.single { it.label == "Stay at Seminar Hall" }
        assertTrue(hall.confidence < 0.9)
    }
}
