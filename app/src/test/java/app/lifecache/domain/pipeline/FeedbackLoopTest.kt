package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.model.FeedbackEntry
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.synthetic.SyntheticGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackLoopTest {
    private val world = SyntheticGenerator(26_11L, Fixtures.clock, Fixtures.zone).generate()
    private val signals = Fixtures.toSignals(world.signals)
    private val runner = PipelineRunner(Fixtures.clock, PipelineConfig(), PlainText) { 0L }
    private val range = TimeRange.ofDays(Fixtures.today, world.days.size, Fixtures.zone)
    private val hero = Fixtures.hero.toString()
    private val wed = Fixtures.hero.minusDays(1).toString()

    private fun run(vararg fb: Pair<String, Feedback>) = runner.runForRange(
        range,
        PipelineInput(
            signals, Fixtures.demoPlaces(world), emptyMap(), Provenance.DEMO,
            fb.mapIndexed { i, (k, a) -> FeedbackEntry(i + 1L, null, null, a, i.toLong(), k, if (a == Feedback.RENAME) "Demo day" else null) },
        ),
    )

    private fun day(out: PipelineOutput, key: String) = out.days.single { it.dayKey == key }
    private fun r2(out: PipelineOutput) = day(out, wed).events.single { it.ruleId?.name == "R2_CONTINUITY_STAY" }
    private fun r3(out: PipelineOutput) = day(out, hero).events.single { it.ruleId?.name == "R3_TRANSIT" }

    @Test fun confirmMakesItDirect() {
        val key = r3(run()).key
        val e = day(run(key to Feedback.CONFIRM), hero).events.single { it.key == key }
        assertEquals(EvidenceClass.DIRECT, e.evidenceClass)
        assertTrue(e.userConfirmed)
        assertEquals(0.95, e.confidence, 1e-9)
        assertEquals(TimestampSource.USER_CONFIRMED, ConfidenceScorer.decode(e.breakdownJson)!!.timeSource)
    }

    @Test fun rejectHidesAndStaysHidden() {
        val key = r3(run()).key
        val out = run(key to Feedback.REJECT)
        assertTrue(day(out, hero).events.single { it.key == key }.hidden)
        assertTrue(day(run(key to Feedback.REJECT), hero).events.filter { it.key == key }.all { it.hidden })
    }

    @Test fun ruleTrustMovesTheNextSimilarInference() {
        val base = r2(run()).confidence
        val key = r3(run()).key
        val rKey = r2(run()).key
        val otherR2 = "i:R2_CONTINUITY_STAY:1:2"
        val raised = r2(run(otherR2 to Feedback.CONFIRM)).confidence
        val lowered = r2(run(otherR2 to Feedback.REJECT)).confidence
        assertTrue("$raised > $base", raised > base)
        assertTrue("$lowered < $base", lowered < base)
        assertEquals(base * 1.05, raised, 1e-9)
        val many = (1..20).map { "i:R2_CONTINUITY_STAY:$it:${it + 1}" to Feedback.REJECT }.toTypedArray()
        assertEquals(base * 0.7, r2(run(*many)).confidence, 1e-9)
        assertFalse(key == rKey)
    }

    @Test fun trustingThePlanResolvesTheConflictAndSurvivesReruns() {
        val conflict = day(run(), hero).contradictions.single { it.type == ContradictionType.PLAN_VS_OBSERVED }
        val pending = day(run(), hero).events.single { it.label == "Stay at Seminar Hall" }.confidence
        listOf(Feedback.TRUST_A to Resolution.USER_TRUSTED_A, Feedback.TRUST_B to Resolution.USER_TRUSTED_B, Feedback.KEEP_BOTH to Resolution.USER_KEEP_BOTH)
            .forEach { (action, expected) ->
                val out = run(conflict.key to action)
                val c = day(out, hero).contradictions.single { it.type == ContradictionType.PLAN_VS_OBSERVED }
                assertEquals(expected, c.resolution)
                assertTrue(day(out, hero).events.single { it.label == "Stay at Seminar Hall" }.confidence > pending)
            }
        val trustedPlan = day(run(conflict.key to Feedback.TRUST_A), hero)
        assertNotNull(trustedPlan.events.singleOrNull { it.label == "Likely: Team sync" })
        val trustedObserved = day(run(conflict.key to Feedback.TRUST_B), hero)
        assertTrue(trustedObserved.events.none { it.label == "Likely: Team sync" })
    }

    @Test fun unknownVenueIsNotSupportedByAStayAtANamedPlace() {
        val plan = signals.first { it.title == "Project Presentation" }
        val elsewhere = signals.map { if (it.id == plan.id) it.copy(text = "City Cinema", metaJson = """{"location":"City Cinema"}""") else it }
        val out = runner.runForRange(range, PipelineInput(elsewhere, Fixtures.demoPlaces(world), emptyMap(), Provenance.DEMO))
        val r1 = day(out, hero).events.singleOrNull { it.label == "Likely: Project Presentation" }
        assertTrue("got ${r1?.confidence}", r1 == null || r1.confidence <= 0.35 + 1e-9)
    }

    @Test fun renameChangesTheLabel() {
        val key = r3(run()).key
        assertEquals("Demo day", day(run(key to Feedback.RENAME), hero).events.single { it.key == key }.label)
    }

    @Test fun graphEdgesAreBuilt() {
        val d = day(run(), hero)
        val types = d.edges.map { it.type }.toSet()
        assertEquals(EdgeType.entries.toSet(), types)
        val r1 = d.events.single { it.label == "Likely: Project Presentation" }
        val derived = d.edges.filter { it.type == EdgeType.DERIVED_FROM && it.from == NodeRef.Event(r1.key) }
        assertTrue(derived.any { it.to is NodeRef.Signal })
        assertTrue(derived.any { it.to == NodeRef.Event(d.events.single { e -> e.label == "Stay at Seminar Hall" }.key) })
        val mention = d.edges.single { it.type == EdgeType.MENTIONS }
        assertEquals(NodeRef.Event(d.events.single { it.label.startsWith("Shared document") }.key), mention.from)
        val next = d.edges.filter { it.type == EdgeType.NEXT }
        assertEquals(d.events.count { it.isTopLevel && !it.hidden } - 1, next.size)
        assertTrue(d.edges.any { it.type == EdgeType.CONFLICTS_WITH })
    }
}
