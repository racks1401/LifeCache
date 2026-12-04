package app.lifecache.domain.report

data class Placement(val index: Int, val page: Int, val top: Float)

object Paginator {
    // Blocks are never split; one taller than a page gets a page to itself and is scaled by the renderer.
    fun paginate(heights: List<Float>, pageHeight: Float, spacing: Float, keepWithNext: Set<Int> = emptySet()): List<Placement> {
        val out = mutableListOf<Placement>()
        var page = 0
        var y = 0f
        heights.forEachIndexed { i, h ->
            val needed = if (i in keepWithNext && i + 1 < heights.size) h + spacing + heights[i + 1] else h
            if (y > 0f && y + needed.coerceAtMost(pageHeight) > pageHeight) {
                page++
                y = 0f
            }
            out += Placement(i, page, y)
            y += minOf(h, pageHeight) + spacing
        }
        return out
    }
}
