package app.lifecache.domain.pipeline

import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.pipeline.Fixtures.at
import app.lifecache.domain.pipeline.Fixtures.hero
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TimestampResolverTest {
    private val resolver = TimestampResolver(PipelineConfig(), PlainText)
    private val min = 60_000L

    @Test fun heroPhotoIsShiftedBackByTheZoneStep() {
        val real = at(hero, 10, 21, 34)
        val exif = at(hero, 4, 51, 34)
        val photo = Fixtures.signal(
            1, SourceType.PHOTO, exif, TimestampSource.EXIF_NO_OFFSET,
            listOf(
                TimeCandidate(exif, TimestampSource.EXIF_NO_OFFSET, "exif"),
                TimeCandidate(real, TimestampSource.MEDIASTORE_TAKEN, "date_taken"),
                TimeCandidate(real, TimestampSource.FILENAME, "filename"),
                TimeCandidate(real + min, TimestampSource.FILE_MTIME, "date_added"),
            ),
        )
        val r = resolver.resolve(photo)
        assertEquals(real, r.signal.startMs)
        assertEquals(TimestampSource.MEDIASTORE_TAKEN, r.signal.timeSource)
        val c = assertNotNull(r.conflict).let { r.conflict!! }
        assertEquals(ContradictionType.TIMESTAMP_CONFLICT, c.type)
        assertEquals(Resolution.AUTO, c.resolution)
        assertEquals("EXIF had no timezone; shifted by 5h30", c.note)
    }

    @Test fun agreeingCandidatesRaiseNothing() {
        val t = at(hero, 12, 0)
        val photo = Fixtures.signal(
            1, SourceType.PHOTO, t, TimestampSource.EXIF_OFFSET,
            listOf(
                TimeCandidate(t, TimestampSource.EXIF_OFFSET, "exif"),
                TimeCandidate(t, TimestampSource.MEDIASTORE_TAKEN, "date_taken"),
                TimeCandidate(t + 2 * min, TimestampSource.FILE_MTIME, "date_added"),
            ),
        )
        val r = resolver.resolve(photo)
        assertEquals(t, r.signal.startMs)
        assertNull(r.conflict)
    }

    @Test fun oldFileTimeOnACopiedPhotoIsNotAConflict() {
        val t = at(hero, 12, 0)
        val photo = Fixtures.signal(
            1, SourceType.PHOTO, t, TimestampSource.EXIF_OFFSET,
            listOf(TimeCandidate(t, TimestampSource.EXIF_OFFSET), TimeCandidate(t + 3 * 24 * 60 * min, TimestampSource.FILE_MTIME)),
        )
        assertNull(resolver.resolve(photo).conflict)
    }

    @Test fun mediaStoreCopyingTheFileTimeDoesNotOutvoteExif() {
        val exif = at(hero, 9, 0)
        val added = at(hero, 18, 7)
        val photo = Fixtures.signal(
            1, SourceType.PHOTO, added, TimestampSource.MEDIASTORE_TAKEN,
            listOf(
                TimeCandidate(added, TimestampSource.MEDIASTORE_TAKEN, "date_taken"),
                TimeCandidate(exif, TimestampSource.EXIF_NO_OFFSET, "exif"),
                TimeCandidate(added, TimestampSource.FILE_MTIME, "date_added"),
            ),
        )
        val r = resolver.resolve(photo)
        assertEquals(exif, r.signal.startMs)
        assertEquals(TimestampSource.EXIF_NO_OFFSET, r.signal.timeSource)
    }

    @Test fun singleCandidateIsLeftAlone() {
        val t = at(hero, 10, 3)
        val voice = Fixtures.signal(1, SourceType.VOICE_NOTE, t, TimestampSource.FILE_MTIME, listOf(TimeCandidate(t + 4 * min, TimestampSource.FILE_MTIME)))
        assertEquals(t, resolver.resolve(voice).signal.startMs)
    }
}
