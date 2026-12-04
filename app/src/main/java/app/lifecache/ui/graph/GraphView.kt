package app.lifecache.ui.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.lifecache.R
import app.lifecache.domain.graph.Graph
import app.lifecache.domain.graph.GraphNode
import app.lifecache.domain.graph.GraphNodeType
import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing

private val GraphHeight = 380.dp
private const val START_ZOOM = 0.65f
private const val MIN_ZOOM = 0.35f
private const val MAX_ZOOM = 3f
private const val EPISODE_W = 150f
private const val EPISODE_H = 54f
private const val MOMENT_W = 140f
private const val MOMENT_H = 48f
private const val SMALL_W = 130f
private const val SMALL_H = 34f
private const val PAN_SLACK = 80f

private fun GraphNode.sizeUnits(): Size = when (type) {
    GraphNodeType.EPISODE -> Size(EPISODE_W, EPISODE_H)
    GraphNodeType.MOMENT -> Size(MOMENT_W, MOMENT_H)
    GraphNodeType.PLACE, GraphNodeType.DOCUMENT -> Size(SMALL_W, SMALL_H)
}

@Composable
fun GraphView(graph: Graph?, focusEventId: Long?, onSelect: (Event) -> Unit, modifier: Modifier = Modifier) {
    if (graph == null || graph.nodes.isEmpty()) {
        Text(
            stringResource(if (graph == null) R.string.graph_loading else R.string.graph_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val colors = LifeCacheTheme.colors
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val neutral = MaterialTheme.colorScheme.outline
    val textColor = MaterialTheme.colorScheme.onSurface
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = textColor, textAlign = TextAlign.Center)
    val inferredTag = stringResource(R.string.evidence_inferred)
    val measurer = rememberTextMeasurer(cacheSize = 0)
    var zoom by remember { mutableFloatStateOf(START_ZOOM) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var framedWidth by remember(focusEventId) { mutableStateOf(0) }
    val screenDensity = LocalDensity.current.density
    val description = stringResource(R.string.cd_graph, graph.nodes.size, graph.edges.size)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(GraphHeight)
                .border(Spacing.hairline, neutral, MaterialTheme.shapes.medium)
                .clipToBounds()
                .semantics { contentDescription = description }
                // Opens on the best match, or on the start of the period.
                .onSizeChanged { size ->
                    if (framedWidth == size.width) return@onSizeChanged
                    framedWidth = size.width
                    val focus = graph.nodes.firstOrNull { it.event?.id == focusEventId } ?: return@onSizeChanged
                    pan = Offset(minOf(0f, size.width / 2f - focus.x * zoom * screenDensity), 0f)
                }
                .pointerInput(graph) {
                    detectTransformGestures { centroid, drag, factor, _ ->
                        val next = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        // Keeps the point under the fingers still while zooming.
                        val moved = centroid - (centroid - pan) * (next / zoom) + drag
                        zoom = next
                        val unit = density
                        val minX = minOf(0f, size.width - graph.width * unit * next) - PAN_SLACK
                        val minY = minOf(0f, size.height - graph.height * unit * next) - PAN_SLACK
                        pan = Offset(moved.x.coerceIn(minX, PAN_SLACK), moved.y.coerceIn(minY, PAN_SLACK))
                    }
                }
                .pointerInput(graph) {
                    detectTapGestures { tap ->
                        val at = (tap - pan) / (zoom * density)
                        graph.nodes.lastOrNull { n ->
                            val s = n.sizeUnits()
                            n.event != null && kotlin.math.abs(at.x - n.x) <= s.width / 2 && kotlin.math.abs(at.y - n.y) <= s.height / 2
                        }?.event?.let(onSelect)
                    }
                },
        ) {
            val unit = density
            translate(pan.x, pan.y) {
                scale(zoom * unit, zoom * unit, pivot = Offset.Zero) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 4f))
                    graph.edges.forEach { e ->
                        val a = graph.node(e.from) ?: return@forEach
                        val b = graph.node(e.to) ?: return@forEach
                        val color: Color = when (e.type) {
                            EdgeType.DERIVED_FROM -> colors.inferred
                            EdgeType.CONFLICTS_WITH -> colors.conflict
                            else -> neutral
                        }
                        drawLine(
                            color, Offset(a.x, a.y), Offset(b.x, b.y),
                            strokeWidth = if (e.type == EdgeType.CONFLICTS_WITH) 2.5f else 1.5f,
                            pathEffect = if (e.type == EdgeType.DERIVED_FROM) dash else null,
                        )
                    }
                }
            }
            // Boxes and text are drawn in pixels so labels stay sharp at any zoom.
            val k = zoom * unit
            graph.nodes.forEach { n ->
                val s = n.sizeUnits()
                val topLeft = Offset(pan.x + (n.x - s.width / 2) * k, pan.y + (n.y - s.height / 2) * k)
                val box = Size(s.width * k, s.height * k)
                if (topLeft.x > size.width || topLeft.y > size.height || topLeft.x + box.width < 0 || topLeft.y + box.height < 0) return@forEach
                val inferred = n.event?.evidenceClass == EvidenceClass.INFERRED
                val stroke = when {
                    n.event == null -> neutral
                    inferred -> colors.inferred
                    else -> colors.direct
                }
                val radius = CornerRadius(8f * k)
                drawRoundRect(surface, topLeft, box, radius)
                drawRoundRect(
                    stroke, topLeft, box, radius,
                    style = Stroke(
                        width = (if (n.type == GraphNodeType.EPISODE) 2.5f else 1.5f) * k,
                        pathEffect = if (inferred) PathEffect.dashPathEffect(floatArrayOf(6f * k, 4f * k)) else null,
                    ),
                )
                val text = if (inferred) "$inferredTag: ${n.label}" else n.label
                val style: TextStyle = labelStyle.copy(fontSize = labelStyle.fontSize * zoom, lineHeight = labelStyle.lineHeight * zoom)
                val width = (box.width - 8f * k).toInt()
                if (width > 20 && zoom > 0.5f) {
                    val laid = measurer.measure(
                        text, style, overflow = TextOverflow.Ellipsis, maxLines = if (s.height > SMALL_H) 2 else 1,
                        constraints = Constraints.fixedWidth(width),
                    )
                    drawText(laid, topLeft = Offset(topLeft.x + 4f * k, topLeft.y + (box.height - laid.size.height) / 2))
                }
            }
        }
        Legend()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    val colors = LifeCacheTheme.colors
    val neutral = MaterialTheme.colorScheme.outline
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        LegendItem(stringResource(R.string.legend_direct), colors.direct, dashed = false, line = false)
        LegendItem(stringResource(R.string.legend_inferred), colors.inferred, dashed = true, line = false)
        LegendItem(stringResource(R.string.legend_context), neutral, dashed = false, line = false)
        LegendItem(stringResource(R.string.legend_derived), colors.inferred, dashed = true, line = true)
        LegendItem(stringResource(R.string.legend_conflict), colors.conflict, dashed = false, line = true)
        LegendItem(stringResource(R.string.legend_link), neutral, dashed = false, line = true)
    }
}

@Composable
private fun LegendItem(text: String, color: Color, dashed: Boolean, line: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Canvas(Modifier.size(width = 20.dp, height = 12.dp)) {
            val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
            if (line) {
                drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), pathEffect = effect)
            } else {
                drawRoundRect(color, cornerRadius = CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx(), pathEffect = effect))
            }
        }
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
