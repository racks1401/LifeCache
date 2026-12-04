package app.lifecache.domain.query

import app.lifecache.domain.model.Contradiction
import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.pipeline.Fixtures
import app.lifecache.domain.pipeline.Fixtures.at
import app.lifecache.domain.pipeline.PipelineInput
import app.lifecache.domain.pipeline.PipelineRunner
import app.lifecache.domain.pipeline.PlainText
import app.lifecache.domain.synthetic.SyntheticGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.abs

class ReconstructionGoldenTest {
    private val config = PipelineConfig()
    private val world = SyntheticGenerator(26_11L, Fixtures.clock, Fixtures.zone).generate()
    private val signals: List<Signal> = Fixtures.toSignals(world.signals)
    private val output = PipelineRunner(Fixtures.clock, config, PlainText) { 0L }.runForRange(
        TimeRange.ofDays(Fixtures.today, world.days.size, Fixtures.zone),
        PipelineInput(signals, Fixtures.demoPlaces(world), emptyMap(), Provenance.DEMO),
    )
    private val parser = QueryParser(Fixtures.clock, Locale.ENGLISH)
    private val hero = Fixtures.hero

    // Mirrors what the repository stores: ids, parent ids and contradiction event ids.
    private val stored: Pair<List<Event>, List<Contradiction>> = run {
        var next = 1L
        val events = mutableListOf<Event>()
        val contradictions = mutableListOf<Contradiction>()
        output.days.forEach { day ->
            val ids = day.events.associate { it.key to next++ }
            day.events.forEach { e ->
                events += Event(
                    ids.getValue(e.key), e.kind, e.parentKey?.let(ids::get), e.startMs, e.endMs, e.placeKey?.toLong(), e.label,
                    e.evidenceClass, e.confidence, e.ruleId, e.explanation, e.breakdownJson, e.userConfirmed, e.hidden,
                    Provenance.DEMO, day.dayKey, e.key,
                )
            }
            day.contradictions.forEach { c ->
                contradictions += Contradiction(
                    next++, c.type, c.signalIdA, c.signalIdB, c.eventKey?.let(ids::get), c.severity, c.resolution, c.note, c.detailJson,
                )
            }
        }
        events to contradictions
    }
    private val signalIdsByEvent: Map<Long, List<Long>> = output.days.flatMap { d -> d.events.map { it } }.let { drafts ->
        stored.first.associate { e -> e.id to (drafts.firstOrNull { it.key == e.key && it.startMs == e.startMs }?.signalIds ?: emptyList()) }
    }

    private fun ask(q: String): ReconstructionResult {
        val parsed = parser.parse(q)
        val byId = signals.associateBy { it.id }
        val matches = stored.first.associate { e ->
            val texts = listOf(e.label) + signalIdsByEvent[e.id].orEmpty().mapNotNull(byId::get).flatMap { listOfNotNull(it.title, it.text) }
            e.id to parsed.keywords.sumOf { k -> texts.count { it.contains(k, ignoreCase = true) }.toDouble() }
        }.filterValues { it > 0 }
        return QueryEngine(config).reconstruct(ReconstructionInput(parsed, stored.first, emptyMap(), stored.second, matches, Fixtures.clock.nowMs()))
    }

    private fun near(a: Long, b: Long) = abs(a - b) <= 60_000L
    private fun entries(r: ReconstructionResult) = r.items.filterIsInstance<TimelineItem.Entry>()
    private fun all(r: ReconstructionResult) = entries(r).flatMap { listOf(it) + it.children }

    @Test fun heroQuestion() {
        val r = ask("What happened during my college presentation last Thursday?")
        val labels = all(r).map { it.event.label }
        listOf(
            "Stay at Hostel", "Trip to Seminar Hall", "Stay at Seminar Hall", "Document saved: Presentation_final.pdf", "Opened Slides",
            "Screenshot", "Likely: Project Presentation", "Recorded audio (4 min 12 s)", "Photo captured",
            "Shared document Presentation_final.pdf in Project Group", "Trip to Canteen", "Stay at Canteen",
            "Likely walked to Library, about 5 min",
        ).forEach { assertTrue("missing $it in $labels", it in labels) }

        val gaps = r.items.filterIsInstance<TimelineItem.NoEvidence>()
        assertEquals(1, gaps.size)
        assertTrue(near(at(hero, 12, 0), gaps.single().startMs) && near(at(hero, 17, 20), gaps.single().endMs))

        assertEquals(
            setOf(ContradictionType.TIMESTAMP_CONFLICT, ContradictionType.LOCATION_OUTLIER, ContradictionType.PLAN_VS_OBSERVED),
            r.contradictions.map { it.type }.toSet(),
        )
        assertEquals(1, r.counts.conflicts)
        assertEquals(2, r.counts.inferred)
        assertEquals(r.counts.moments, r.counts.direct + r.counts.inferred)
        assertEquals(1, r.counts.duplicatesHidden)
        val focus = all(r).single { it.event.id == r.focusEventId }
        assertEquals("Stay at Seminar Hall", focus.event.label)
        assertTrue(all(r).filter { it.event.evidenceClass == EvidenceClass.INFERRED }.all { it.event.confidence <= 0.70 })
        assertTrue(r.coverage.unknownMin in 300..330)
        assertTrue(r.coverage.inferredMin in 7..9)
        assertNotNull(r.overallConfidence)
    }

    @Test fun timelineOrderIsChronological() {
        val r = ask("last Thursday")
        assertEquals(r.items.map { it.startMs }.sorted(), r.items.map { it.startMs })
        assertNull(r.focusEventId)
    }

    @Test fun wednesdayHasTheContinuityInference() {
        val r = ask("last Wednesday")
        val stayed = all(r).single { it.event.label == "Likely stayed at Library" }
        assertEquals(EvidenceClass.INFERRED, stayed.event.evidenceClass)
    }

    @Test fun fridayIsLowConfidence() {
        val r = ask("27 Nov")
        assertEquals(all(r).map { "${it.event.label} ${it.event.dayKey} ${it.event.startMs - at(hero.plusDays(1), 0, 0)}" }.toString(), 2, all(r).size)
        assertTrue("${r.overallConfidence}", r.overallConfidence!! < config.mediumConfidenceMin)
        assertTrue(r.coverage.unknownMin > 20 * 60)
    }

    @Test fun sundayIsHonestlyEmpty() {
        val r = ask("29 Nov")
        assertTrue(all(r).map { "${it.event.label} ${it.event.dayKey} ${it.event.startMs} ${it.event.endMs}" }.toString(), r.isEmpty)
        assertNull(r.overallConfidence)
        val gap = r.items.single() as TimelineItem.NoEvidence
        assertEquals(TimeRange.ofDay(java.time.LocalDate.of(2026, 11, 29), Fixtures.zone), TimeRange(gap.startMs, gap.endMs))
    }
}
