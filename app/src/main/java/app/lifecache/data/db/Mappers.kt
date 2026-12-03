package app.lifecache.data.db

import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.Signal

fun RawSignal.toEntity(ingestedAtMs: Long) = SignalEntity(
    sourceType = sourceType, externalId = externalId, kind = kind, startMs = startMs, endMs = endMs,
    zoneId = zoneId, timeSource = timeSource, timeCandidates = timeCandidates, lat = lat, lon = lon,
    accuracyM = accuracyM, title = title, text = text, uri = uri, metaJson = metaJson,
    provenance = provenance, contentHash = contentHash, ingestedAtMs = ingestedAtMs,
)

fun SignalEntity.toDomain() = Signal(
    id = id, sourceType = sourceType, externalId = externalId, kind = kind, startMs = startMs, endMs = endMs,
    zoneId = zoneId, timeSource = timeSource, timeCandidates = timeCandidates, lat = lat, lon = lon,
    accuracyM = accuracyM, title = title, text = text, uri = uri, metaJson = metaJson,
    provenance = provenance, contentHash = contentHash, ingestedAtMs = ingestedAtMs,
)
