package app.lifecache.domain.pipeline

import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimestampSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfidenceScorerTest {
    private val config = PipelineConfig()
    private val scorer = ConfidenceScorer(config)
    private val t = Fixtures.at(Fixtures.hero, 10, 0)
    private val eps = 1e-9

    private fun photo(id: Long) = Fixtures.signal(id, SourceType.PHOTO, t, TimestampSource.EXIF_OFFSET)

    @Test fun singleStrongSignal() {
        val b = scorer.score(listOf(photo(1)))
        assertEquals(0.85, b.confidence, eps)
        assertEquals(1, b.signals.size)
        assertEquals(0.85, b.signals.single().contribution, eps)
    }

    @Test fun redundantSameSourceCountsHalf() {
        val b = scorer.score(listOf(photo(1), photo(2)))
        assertEquals(1 - (1 - 0.85) * (1 - 0.425), b.confidence, eps)
        assertEquals(0.0, b.corroborationBonus, eps)
    }

    @Test fun twoSourcesGetOneBonus() {
        val audio = Fixtures.signal(2, SourceType.VOICE_NOTE, t, TimestampSource.FILE_MTIME)
        val b = scorer.score(listOf(photo(1), audio))
        assertEquals(0.05, b.corroborationBonus, eps)
        assertEquals(1 - (1 - 0.85) * (1 - 0.8 * 0.55) + 0.05, b.confidence, eps)
    }

    @Test fun bonusIsCappedAtTwo() {
        val doc = Fixtures.signal(2, SourceType.DOCUMENT, t, TimestampSource.FILE_MTIME)
        val app = Fixtures.signal(3, SourceType.APP_ACTIVITY, t)
        val msg = Fixtures.signal(4, SourceType.MESSAGE, t)
        assertEquals(0.10, scorer.score(listOf(doc, app, msg)).corroborationBonus, eps)
    }

    @Test fun locationAccuracyLowersQuality() {
        val sharp = Fixtures.point(1, t, 0.0, 0.0, acc = 10.0)
        val vague = Fixtures.point(2, t, 0.0, 0.0, acc = 150.0)
        assertEquals(0.95, scorer.quality(sharp), eps)
        assertEquals(0.25, scorer.quality(vague), eps)
        assertEquals(0.2, scorer.quality(Fixtures.point(3, t, 0.0, 0.0, acc = 900.0)), eps)
        assertTrue(scorer.score(listOf(sharp)).confidence > scorer.score(listOf(vague)).confidence)
    }

    @Test fun clampedToBounds() {
        val many = (1L..40L).map { Fixtures.point(it, t, 0.0, 0.0, acc = 5.0) }
        assertEquals(0.99, scorer.score(many).confidence, eps)
        val weak = Fixtures.point(1, t, 0.0, 0.0, acc = 900.0).copy(timeSource = TimestampSource.FILE_MTIME)
        assertEquals(0.088, scorer.score(listOf(weak)).confidence, eps)
        assertEquals(0.05, scorer.score(emptyList()).confidence, eps)
    }

    @Test fun openContradictionPenalises() {
        val b = scorer.score(listOf(photo(1)), maxOpenSeverity = 1.0)
        assertEquals(0.85 * 0.75, b.confidence, eps)
    }

    @Test fun breakdownRoundTrips() {
        val b = scorer.score(listOf(photo(1)), hiddenDuplicates = 1)
        assertEquals(b, ConfidenceScorer.decode(ConfidenceScorer.encode(b)))
    }
}
