package app.lifecache.data.db

import app.lifecache.domain.model.Contradiction
import app.lifecache.domain.model.Event

fun EventEntity.toDomain() = Event(
    id = id, kind = kind, parentId = parentId, startMs = startMs, endMs = endMs, placeId = placeId, label = label,
    evidenceClass = evidenceClass, confidence = confidence, ruleId = ruleId, explanation = explanation,
    breakdownJson = breakdownJson, userConfirmed = userConfirmed, hidden = hidden, provenance = provenance,
    dayKey = dayKey, key = eventKey,
)

fun ContradictionEntity.toDomain() = Contradiction(
    id = id, type = type, signalIdA = signalIdA, signalIdB = signalIdB, eventId = eventId, severity = severity,
    resolution = resolution, note = note, detailJson = detailJson,
)
