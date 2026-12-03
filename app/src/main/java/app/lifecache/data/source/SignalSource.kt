package app.lifecache.data.source

import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import java.time.Instant

/**
 * One adapter per kind of trace. Adapters map platform data into [RawSignal].
 * They never throw for a missing permission: they report it in [availability]
 * and return an empty list from [read].
 */
interface SignalSource {
    val type: SourceType
    val requiredPermissions: List<String>
    suspend fun availability(): SourceAvailability
    suspend fun read(range: TimeRange, since: Instant?): List<RawSignal>
}
