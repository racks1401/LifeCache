package app.lifecache.domain.graph

import app.lifecache.domain.model.Edge
import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.NodeKind
import app.lifecache.domain.model.Provenance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphLayoutTest {
    private fun event(id: Long, start: Long, kind: EventKind = EventKind.EPISODE, parent: Long? = null, place: Long? = null, hidden: Boolean = false) =
        Event(id, kind, parent, start, start + 10, place, "e$id", EvidenceClass.DIRECT, 0.9, null, "", "", false, hidden, Provenance.DEMO, "d")

    @Test fun columnsFollowTimeAndMomentsHangBelow() {
        val graph = GraphLayout.layout(
            GraphInput(
                events = listOf(event(2, 100, place = 7), event(1, 0, place = 7), event(3, 110, EventKind.MOMENT, parent = 2), event(4, 5, hidden = true)),
                edges = listOf(
                    Edge(1, 2, EdgeType.NEXT, 1.0),
                    Edge(3, 50, EdgeType.MENTIONS, 1.0, NodeKind.EVENT, NodeKind.SIGNAL),
                    Edge(1, 7, EdgeType.AT_PLACE, 1.0, NodeKind.EVENT, NodeKind.PLACE),
                    Edge(4, 1, EdgeType.NEXT, 1.0),
                    Edge(3, 60, EdgeType.PRODUCED, 1.0, NodeKind.EVENT, NodeKind.SIGNAL),
                ),
                placeLabels = mapOf(7L to "Hall"),
                documents = mapOf(50L to "slides.pdf"),
            ),
        )
        fun node(kind: NodeKind, id: Long) = graph.node(NodeId(kind, id))!!
        assertTrue(node(NodeKind.EVENT, 1).x < node(NodeKind.EVENT, 2).x)
        assertEquals(node(NodeKind.EVENT, 2).x, node(NodeKind.EVENT, 3).x)
        assertTrue(node(NodeKind.EVENT, 3).y > node(NodeKind.EVENT, 2).y)
        assertTrue(node(NodeKind.PLACE, 7).y < node(NodeKind.EVENT, 1).y)
        assertTrue(node(NodeKind.SIGNAL, 50).y > node(NodeKind.EVENT, 3).y)
        assertEquals(5, graph.nodes.size)
        assertEquals(3, graph.edges.size)
    }

    @Test fun emptyInputGivesEmptyGraph() =
        assertTrue(GraphLayout.layout(GraphInput(emptyList(), emptyList(), emptyMap(), emptyMap())).nodes.isEmpty())
}
