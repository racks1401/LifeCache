package app.lifecache.data.source

import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import java.time.Instant

// A missing permission is reported by availability(); read() then returns an empty list.
interface SignalSource {
    val type: SourceType
    val requiredPermissions: List<String>
    suspend fun availability(): SourceAvailability
    suspend fun read(range: TimeRange, since: Instant?): List<RawSignal>
}
