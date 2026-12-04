package app.lifecache.ui.reconstruction

import android.content.Context
import app.lifecache.R
import app.lifecache.data.export.PdfReport
import app.lifecache.data.export.ReportBlock
import app.lifecache.data.export.ReportEntry
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.query.ReconstructionResult
import app.lifecache.domain.query.TimelineItem
import app.lifecache.ui.components.formatConfidence
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Strings the composables already produced for the screen, plus the context for the rest.
data class ReportHeadings(val interpretation: String, val headline: String, val summary: String)

object ReportBuilder {
    fun build(context: Context, result: ReconstructionResult, headings: ReportHeadings, zone: ZoneId): PdfReport {
        val res = context.resources
        val config = PipelineConfig()
        fun time(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
        fun span(a: Long, b: Long) = if (b - a >= 60_000L) context.getString(R.string.days_time_range, time(a), time(b)) else time(a)

        fun entry(item: TimelineItem.Entry, nested: Boolean): ReportBlock {
            val e = item.event
            val inferred = e.evidenceClass == EvidenceClass.INFERRED
            val band = context.getString(
                when (config.band(e.confidence).name) {
                    "HIGH" -> R.string.confidence_high
                    "MEDIUM" -> R.string.confidence_medium
                    else -> R.string.confidence_low
                },
            )
            val notes = buildList {
                if (e.userConfirmed) add(context.getString(R.string.badge_confirmed))
                if (item.duplicatesHidden > 0) {
                    add(res.getQuantityString(R.plurals.days_duplicates_hidden, item.duplicatesHidden, item.duplicatesHidden))
                }
                if (item.conflicts.any { it.resolution == Resolution.PENDING }) add(context.getString(R.string.badge_conflict))
            }
            return ReportBlock.Entry(
                ReportEntry(
                    time = span(e.startMs, e.endMs), title = e.label,
                    classLabel = context.getString(if (inferred) R.string.evidence_inferred else R.string.evidence_direct),
                    confidence = "$band ${formatConfidence(e.confidence)}", inferred = inferred, nested = nested, notes = notes,
                ),
            )
        }

        val blocks = buildList {
            add(ReportBlock.Paragraph(headings.interpretation))
            add(ReportBlock.Paragraph("${headings.headline}\n${headings.summary}"))
            val c = result.coverage
            add(
                ReportBlock.Coverage(
                    result.range.startMs, result.range.endMs, c.segments,
                    context.getString(R.string.report_coverage_legend, c.directMin, c.inferredMin, c.unknownMin),
                ),
            )
            add(ReportBlock.Heading(context.getString(R.string.view_timeline)))
            result.items.forEach { item ->
                when (item) {
                    is TimelineItem.Entry -> {
                        add(entry(item, nested = false))
                        item.children.forEach { add(entry(it, nested = true)) }
                    }
                    is TimelineItem.NoEvidence ->
                        add(ReportBlock.Gap(span(item.startMs, item.endMs), context.getString(R.string.no_evidence)))
                }
            }
            add(ReportBlock.Heading(context.getString(R.string.sheet_conflicts)))
            if (result.contradictions.isEmpty()) add(ReportBlock.Paragraph(context.getString(R.string.report_no_conflicts)))
            result.contradictions.forEach {
                val status = context.getString(
                    when (it.resolution) {
                        Resolution.AUTO -> R.string.resolution_auto
                        Resolution.PENDING -> R.string.resolution_pending
                        Resolution.USER_TRUSTED_A -> R.string.resolution_trusted_a
                        Resolution.USER_TRUSTED_B -> R.string.resolution_trusted_b
                        Resolution.USER_KEEP_BOTH -> R.string.resolution_keep_both
                    },
                )
                add(ReportBlock.Paragraph("${it.note}\n$status"))
            }
        }
        return PdfReport(
            title = context.getString(R.string.report_title), blocks = blocks,
            footer = context.getString(R.string.report_footer),
            pageLabel = { n, total -> context.getString(R.string.report_page, n, total) },
        )
    }
}
