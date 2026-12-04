package app.lifecache.domain.graph

import app.lifecache.domain.model.Edge
import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.NodeKind

enum class GraphNodeType { EPISODE, MOMENT, PLACE, DOCUMENT }

data class NodeId(val kind: NodeKind, val id: Long)

data class GraphNode(
    val id: NodeId,
    val type: GraphNodeType,
    val label: String,
    val event: Event?,
    // Centre in layout units.
    val x: Float,
    val y: Float,
)

data class GraphEdge(val from: NodeId, val to: NodeId, val type: EdgeType)

data class Graph(val nodes: List<GraphNode>, val edges: List<GraphEdge>, val width: Float, val height: Float) {
    private val byId = nodes.associateBy { it.id }
    fun node(id: NodeId): GraphNode? = byId[id]
}

data class GraphInput(
    val events: List<Event>,
    val edges: List<Edge>,
    val placeLabels: Map<Long, String>,
    val documents: Map<Long, String>,
)

object GraphLayout {
    const val COLUMN = 180f
    const val ROW = 76f
    const val PLACE_Y = 40f
    const val EPISODE_Y = 140f
    private const val MARGIN = 100f

    // Columns follow time; moments hang under their episode, places sit above, documents below.
    fun layout(input: GraphInput): Graph {
        val visible = input.events.filter { !it.hidden }.distinctBy { it.id }
        if (visible.isEmpty()) return Graph(emptyList(), emptyList(), 0f, 0f)
        val ids = visible.map { it.id }.toSet()
        val tops = visible.filter { it.parentId == null || it.parentId !in ids }
            .sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.id }))
        val children = visible.filter { it.parentId != null && it.parentId in ids }
            .sortedWith(compareBy({ it.startMs }, { it.id })).groupBy { it.parentId!! }

        val nodes = mutableListOf<GraphNode>()
        val columnOfPlace = mutableMapOf<Long, MutableList<Float>>()
        var deepest = EPISODE_Y
        tops.forEachIndexed { column, top ->
            val x = MARGIN + column * COLUMN
            nodes += eventNode(top, x, EPISODE_Y)
            top.placeId?.let { columnOfPlace.getOrPut(it) { mutableListOf() } += x }
            children[top.id].orEmpty().forEachIndexed { row, child ->
                val y = EPISODE_Y + ROW * (row + 1)
                nodes += eventNode(child, x, y)
                deepest = maxOf(deepest, y)
            }
        }

        val placeX = columnOfPlace.entries.sortedWith(compareBy({ it.value.first() }, { it.key }))
        var lastPlaceX = -COLUMN
        for ((placeId, xs) in placeX) {
            val label = input.placeLabels[placeId] ?: continue
            val x = maxOf(xs.average().toFloat(), lastPlaceX + COLUMN * 0.8f)
            lastPlaceX = x
            nodes += GraphNode(NodeId(NodeKind.PLACE, placeId), GraphNodeType.PLACE, label, null, x, PLACE_Y)
        }

        val eventX = nodes.filter { it.id.kind == NodeKind.EVENT }.associate { it.id.id to it.x }
        val documentLinks = input.edges.filter {
            (it.type == EdgeType.MENTIONS || it.type == EdgeType.PRODUCED) && it.toKind == NodeKind.SIGNAL &&
                it.toId in input.documents && it.fromId in eventX
        }
        val documentY = deepest + ROW * 1.5f
        var lastDocX = -COLUMN
        documentLinks.groupBy { it.toId }.entries
            .map { (signal, links) -> signal to links.map { eventX.getValue(it.fromId) }.average().toFloat() }
            .sortedWith(compareBy({ it.second }, { it.first }))
            .forEach { (signal, wanted) ->
                val x = maxOf(wanted, lastDocX + COLUMN * 0.9f)
                lastDocX = x
                nodes += GraphNode(
                    NodeId(NodeKind.SIGNAL, signal), GraphNodeType.DOCUMENT, input.documents.getValue(signal), null, x, documentY,
                )
            }

        val present = nodes.map { it.id }.toSet()
        val edges = input.edges
            .map { GraphEdge(NodeId(it.fromKind, it.fromId), NodeId(it.toKind, it.toId), it.type) }
            .filter { it.from in present && it.to in present && it.from != it.to }
            .distinct()
        return Graph(nodes, edges, nodes.maxOf { it.x } + MARGIN, nodes.maxOf { it.y } + MARGIN / 2)
    }

    private fun eventNode(e: Event, x: Float, y: Float) = GraphNode(
        NodeId(NodeKind.EVENT, e.id),
        if (e.kind == EventKind.EPISODE) GraphNodeType.EPISODE else GraphNodeType.MOMENT,
        e.label, e, x, y,
    )
}
