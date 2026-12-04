package app.lifecache.data.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import app.lifecache.domain.query.CoverageKind
import app.lifecache.domain.report.Paginator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

private const val PAGE_W = 595
private const val PAGE_H = 842
private const val MARGIN = 40f
private const val FOOTER_H = 28f
private const val SPACING = 6f
private const val PAD = 8f
private const val NEST_INDENT = 20f

// Print colours: the light theme accents, dark enough on white paper.
private val Direct = Color.rgb(0x0B, 0x75, 0x56)
private val Inferred = Color.rgb(0x6A, 0x47, 0xD1)
private val Unknown = Color.rgb(0x67, 0x72, 0x85)
private val Ink = Color.rgb(0x0E, 0x14, 0x1B)
private val Soft = Color.rgb(0x4A, 0x56, 0x68)

class PdfExporter @Inject constructor(@ApplicationContext private val context: Context) {

    suspend fun export(report: PdfReport): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, FILE_NAME)
        val document = render(report)
        try {
            file.outputStream().use(document::writeTo)
        } finally {
            document.close()
        }
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    fun render(report: PdfReport): PdfDocument {
        val width = PAGE_W - 2 * MARGIN
        val body = PAGE_H - 2 * MARGIN - FOOTER_H
        val all = listOf<ReportBlock>(ReportBlock.Heading(report.title)) + report.blocks
        val heights = all.map { draw(null, it, width) }
        val headings = all.indices.filter { all[it] is ReportBlock.Heading }.toSet()
        val placements = Paginator.paginate(heights, body, SPACING, headings)
        val pages = placements.maxOf { it.page } + 1
        val document = PdfDocument()
        for (n in 0 until pages) {
            val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, n + 1).create())
            val canvas = page.canvas
            placements.filter { it.page == n }.forEach { p ->
                canvas.save()
                canvas.translate(MARGIN, MARGIN + p.top)
                if (heights[p.index] > body) (body / heights[p.index]).let { canvas.scale(it, it) }
                draw(canvas, all[p.index], width)
                canvas.restore()
            }
            val small = paint(8f, Soft)
            canvas.drawText(report.footer, MARGIN, PAGE_H - MARGIN, small)
            val label = report.pageLabel(n + 1, pages)
            canvas.drawText(label, PAGE_W - MARGIN - small.measureText(label), PAGE_H - MARGIN, small)
            document.finishPage(page)
        }
        return document
    }

    // With a null canvas this only measures.
    private fun draw(canvas: Canvas?, block: ReportBlock, width: Float): Float = when (block) {
        is ReportBlock.Heading -> text(canvas, block.text, paint(15f, Ink, bold = true), 0f, 0f, width) + 2f
        is ReportBlock.Paragraph -> text(canvas, block.text, paint(10f, Ink), 0f, 0f, width)
        is ReportBlock.Coverage -> coverage(canvas, block, width)
        is ReportBlock.Entry -> entry(canvas, block.entry, width)
        is ReportBlock.Gap -> gap(canvas, block, width)
    }

    private fun entry(canvas: Canvas?, e: ReportEntry, width: Float): Float {
        val left = if (e.nested) NEST_INDENT else 0f
        val inner = width - left - 2 * PAD - 4f
        val color = if (e.inferred) Inferred else Direct
        val lines = listOf(
            "${e.time}    ${e.classLabel}    ${e.confidence}" to paint(9f, color, bold = true),
            e.title to paint(if (e.nested) 10f else 11f, Ink, bold = !e.nested),
        ) + e.notes.map { it to paint(8.5f, Soft) }
        val height = lines.sumOf { (t, p) -> text(null, t, p, 0f, 0f, inner).toDouble() }.toFloat() + 2 * PAD
        if (canvas != null) {
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                this.color = color
                strokeWidth = 1.2f
                if (e.inferred) pathEffect = DashPathEffect(floatArrayOf(5f, 3f), 0f)
            }
            canvas.drawRoundRect(RectF(left, 0f, width, height), 6f, 6f, border)
            var y = PAD
            lines.forEach { (t, p) -> y += text(canvas, t, p, left + PAD + 4f, y, inner) }
        }
        return height
    }

    private fun gap(canvas: Canvas?, g: ReportBlock.Gap, width: Float): Float {
        val height = 34f
        if (canvas != null) {
            hatch(canvas, RectF(0f, 0f, width, height))
            val white = Paint().apply { color = Color.WHITE }
            val label = "${g.label}    ${g.time}"
            val p = paint(10f, Ink, bold = true)
            canvas.drawRect(PAD, 8f, PAD * 2 + p.measureText(label), 27f, white)
            canvas.drawText(label, PAD * 1.5f, 21f, p)
        }
        return height
    }

    private fun coverage(canvas: Canvas?, c: ReportBlock.Coverage, width: Float): Float {
        val bar = 14f
        if (canvas != null) {
            val span = (c.endMs - c.startMs).coerceAtLeast(1L).toFloat()
            c.segments.forEach { s ->
                val rect = RectF((s.startMs - c.startMs) / span * width, 0f, (s.endMs - c.startMs) / span * width, bar)
                when (s.kind) {
                    CoverageKind.DIRECT -> canvas.drawRect(rect, Paint().apply { color = Direct })
                    CoverageKind.INFERRED -> canvas.drawRect(
                        rect,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            color = Inferred
                            strokeWidth = 2f
                            pathEffect = DashPathEffect(floatArrayOf(3f, 2f), 0f)
                        },
                    )
                    CoverageKind.UNKNOWN -> hatch(canvas, rect)
                }
            }
        }
        return bar + 4f + text(canvas, c.legend, paint(8.5f, Soft), 0f, bar + 4f, width)
    }

    private fun hatch(canvas: Canvas, rect: RectF) {
        canvas.save()
        canvas.clipRect(rect)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Unknown; strokeWidth = 0.8f }
        var x = rect.left - rect.height()
        while (x < rect.right) {
            canvas.drawLine(x, rect.bottom, x + rect.height(), rect.top, p)
            x += 6f
        }
        canvas.restore()
    }

    private fun text(canvas: Canvas?, value: String, paint: TextPaint, x: Float, y: Float, width: Float): Float {
        val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        if (canvas != null) {
            canvas.save()
            canvas.translate(x, y)
            layout.draw(canvas)
            canvas.restore()
        }
        return layout.height.toFloat()
    }

    private fun paint(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    companion object {
        const val DIR = "reports"
        const val FILE_NAME = "lifecache-report.pdf"
    }
}
