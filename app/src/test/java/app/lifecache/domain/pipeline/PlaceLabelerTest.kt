package app.lifecache.domain.pipeline

import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Place
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.pipeline.Fixtures.at
import app.lifecache.domain.pipeline.Fixtures.east
import app.lifecache.domain.pipeline.Fixtures.north
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceLabelerTest {
    private val labeler = PlaceLabeler(PipelineConfig(), PlainText, Fixtures.zone)

    private fun stay(day: Int, h: Int, northM: Double, hours: Int = 1): Stay {
        val start = at(Fixtures.hero.minusDays(day.toLong()), h, 0)
        return Stay(start, start + hours * 3_600_000L, north(northM), east(0.0), emptyList())
    }

    private fun toPlaces(drafts: List<PlaceDraft>) = drafts.mapIndexed { i, d ->
        Place(d.id ?: (100L + i), d.label, d.centerLat, d.centerLon, d.radiusM, d.visitCount, d.labelSource, Provenance.REAL)
    }

    @Test fun chainedClusterIsStableAcrossRuns() {
        val stays = listOf(stay(1, 10, 0.0), stay(2, 10, 90.0), stay(3, 10, 180.0), stay(4, 10, 270.0))
        val first = labeler.label(stays, emptyList())
        assertEquals(1, first.places.size)
        val second = labeler.label(stays, toPlaces(first.places))
        assertEquals(1, second.places.size)
        assertEquals(stays.size, second.placeOf.size)
    }

    @Test fun homeNeedsThreeNights() {
        val home = (1..3).map { stay(it, 22, 0.0, hours = 9) }
        val campus = (1..2).map { stay(it, 10, 2000.0) }
        val labels = labeler.label(home + campus, emptyList()).places.map { it.label }.toSet()
        assertEquals(setOf("Home", "Campus"), labels)
    }

    @Test fun userLabelIsKept() {
        val stays = (1..2).map { stay(it, 10, 0.0) }
        val user = Place(7, "Lab", north(0.0), east(0.0), 100.0, 0, LabelSource.USER, Provenance.REAL)
        val out = labeler.label(stays, listOf(user))
        assertEquals(listOf("Lab"), out.places.map { it.label })
        assertEquals(2, out.places.single().visitCount)
    }
}
