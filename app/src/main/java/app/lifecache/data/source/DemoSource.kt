package app.lifecache.data.source

import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SourceAvailability
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.synthetic.SyntheticWorld
import java.time.Instant

class DemoSource(override val type: SourceType, private val world: SyntheticWorld) : SignalSource {
    override val requiredPermissions: List<String> = emptyList()

    override suspend fun availability() = SourceAvailability.GRANTED

    override suspend fun read(range: TimeRange, since: Instant?): List<RawSignal> =
        world.signals.filter { it.sourceType == type && it.startMs in range }
}
