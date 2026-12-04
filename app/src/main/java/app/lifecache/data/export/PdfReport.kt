package app.lifecache.data.export

import app.lifecache.domain.query.CoverageSegment

// Already worded by the UI, so the renderer only lays out and draws.
data class ReportEntry(
    val time: String,
    val title: String,
    val classLabel: String,
    val confidence: String,
    val inferred: Boolean,
    val nested: Boolean,
    val notes: List<String> = emptyList(),
)

sealed interface ReportBlock {
    data class Entry(val entry: ReportEntry) : ReportBlock
    data class Gap(val time: String, val label: String) : ReportBlock
    data class Heading(val text: String) : ReportBlock
    data class Paragraph(val text: String) : ReportBlock
    data class Coverage(val startMs: Long, val endMs: Long, val segments: List<CoverageSegment>, val legend: String) : ReportBlock
}

data class PdfReport(val title: String, val blocks: List<ReportBlock>, val footer: String, val pageLabel: (Int, Int) -> String)
