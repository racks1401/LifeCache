package app.lifecache.domain.util

import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UtilTest {
    @Test fun provisionalPicksHighestQuality() {
        val c = listOf(
            TimeCandidate(1, TimestampSource.FILE_MTIME),
            TimeCandidate(2, TimestampSource.EXIF_NO_OFFSET),
            TimeCandidate(3, TimestampSource.MEDIASTORE_TAKEN),
            TimeCandidate(4, TimestampSource.FILENAME),
        )
        assertEquals(3L, ProvisionalTime.pick(c)!!.epochMs)
        assertNull(ProvisionalTime.pick(emptyList()))
    }

    @Test fun provisionalTieKeepsFirst() {
        val c = listOf(TimeCandidate(1, TimestampSource.FILE_MTIME, "added"), TimeCandidate(2, TimestampSource.FILE_MTIME, "modified"))
        assertEquals(1L, ProvisionalTime.pick(c)!!.epochMs)
    }

    @Test fun metaRoundTrip() {
        val json = Meta.of("b" to 2, "a" to "x", "skip" to null, "flag" to true)
        assertEquals("""{"a":"x","b":2,"flag":true}""", json)
        assertEquals(mapOf("a" to "x", "b" to "2", "flag" to "true"), Meta.read(json))
        assertEquals(emptyMap<String, String>(), Meta.read("not json"))
    }

    @Test fun contentHashDependsOnHeadAndSize() {
        val a = ContentHash.of("hello".byteInputStream(), 5)
        assertEquals(a, ContentHash.of("hello".byteInputStream(), 5))
        assert(a != ContentHash.of("hello".byteInputStream(), 6))
        assert(a != ContentHash.of("hellp".byteInputStream(), 5))
    }

    @Test fun categorizer() {
        assertEquals(AppCategory.MESSAGING, AppCategorizer.categorize("com.whatsapp"))
        assertEquals(AppCategory.PRESENTATION, AppCategorizer.categorize("com.microsoft.office.powerpoint"))
        assertEquals(AppCategory.MESSAGING, AppCategorizer.categorize("x.y", AppCategorizer.PlatformCategory.SOCIAL))
        assertEquals(AppCategory.OTHER, AppCategorizer.categorize("x.y"))
    }
}
