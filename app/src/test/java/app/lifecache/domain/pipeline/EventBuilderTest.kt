package app.lifecache.domain.pipeline

import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Test

class EventBuilderTest {
    private val config = PipelineConfig()
    private val builder = EventBuilder(config, PlainText, ConfidenceScorer(config))
    private val t = Fixtures.at(Fixtures.hero, 8, 27, 43)

    private fun session(id: Long, start: Long, pkg: String) =
        Fixtures.signal(id, SourceType.APP_ACTIVITY, start).copy(endMs = start + 34_000, title = pkg, metaJson = """{"package":"$pkg"}""")

    @Test fun repeatedSyncsOfOneSessionCountAsDuplicates() {
        val signals = listOf(session(1, t, "chrome"), session(2, t + 1_000, "chrome"), session(3, t, "gmail"))
        val day = builder.build(
            TimeRange.ofDay(Fixtures.hero, Fixtures.zone), signals, Movement(emptyList(), emptyList()),
            PlaceAssignment(emptyList(), emptyMap()), emptyList(),
        )
        assertEquals(2, day.events.size)
        val chrome = day.events.single { it.label == "Opened chrome" }
        assertEquals(1, chrome.hiddenDuplicates)
        assertEquals(0.75, chrome.confidence, 1e-9)
    }
}
