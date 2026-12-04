package app.lifecache.domain.pipeline

import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass

object GraphBuilder {

    fun build(events: List<DraftEvent>, contradictions: List<DraftContradiction>): List<DraftEdge> {
        val visible = events.filterNot { it.hidden }
        val edges = mutableListOf<DraftEdge>()
        visible.filter { it.isTopLevel }.sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.key })).zipWithNext().forEach { (a, b) ->
            edges += DraftEdge(NodeRef.Event(a.key), NodeRef.Event(b.key), EdgeType.NEXT)
        }
        events.forEach { e ->
            val from = NodeRef.Event(e.key)
            e.placeKey?.let { edges += DraftEdge(from, NodeRef.Place(it), EdgeType.AT_PLACE) }
            if (e.kind == EventKind.MOMENT && e.ruleId == null) {
                e.signalIds.forEach { edges += DraftEdge(from, NodeRef.Signal(it), EdgeType.PRODUCED) }
            }
            e.mentionsSignalId?.let { edges += DraftEdge(from, NodeRef.Signal(it), EdgeType.MENTIONS) }
            if (e.ruleId != null) {
                e.derivedFromKeys.forEach { edges += DraftEdge(from, NodeRef.Event(it), EdgeType.DERIVED_FROM) }
                e.derivedFromSignals.forEach { edges += DraftEdge(from, NodeRef.Signal(it), EdgeType.DERIVED_FROM) }
            }
        }
        val owner = events.filter { it.evidenceClass == EvidenceClass.DIRECT || it.ruleId == null }
        fun nodeFor(signalId: Long): NodeRef =
            owner.firstOrNull { signalId in it.signalIds }?.let { NodeRef.Event(it.key) } ?: NodeRef.Signal(signalId)
        contradictions.forEach { c ->
            val b = c.signalIdB ?: return@forEach
            val a = nodeFor(c.signalIdA)
            val to = c.eventKey?.takeIf { c.signalIdA !in (owner.firstOrNull { it.key == c.eventKey }?.signalIds ?: emptyList()) }
                ?.let { NodeRef.Event(it) } ?: nodeFor(b)
            if (a != to) edges += DraftEdge(a, to, EdgeType.CONFLICTS_WITH, c.severity)
        }
        return edges.distinct()
    }
}
