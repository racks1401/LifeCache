package app.lifecache.domain.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaginatorTest {
    @Test fun blocksAreNeverCut() {
        val heights = List(30) { 40f + it % 3 * 25f }
        val placed = Paginator.paginate(heights, pageHeight = 300f, spacing = 6f)
        assertEquals(heights.size, placed.size)
        assertTrue(placed.all { it.top + heights[it.index] <= 300f })
        assertTrue(placed.zipWithNext().all { (a, b) -> b.page > a.page || b.top >= a.top + heights[a.index] })
        assertTrue(placed.last().page > 0)
    }

    @Test fun headingStaysWithWhatFollows() {
        val placed = Paginator.paginate(listOf(250f, 20f, 60f), pageHeight = 300f, spacing = 0f, keepWithNext = setOf(1))
        assertEquals(1, placed[1].page)
        assertEquals(1, placed[2].page)
    }

    @Test fun oversizedBlockGetsItsOwnPage() {
        val placed = Paginator.paginate(listOf(50f, 900f, 50f), pageHeight = 300f, spacing = 6f)
        assertEquals(listOf(0, 1, 2), placed.map { it.page })
    }
}
