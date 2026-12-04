package app.lifecache.data.repo

import app.lifecache.core.time.Clock
import app.lifecache.data.db.IngestStateDao
import app.lifecache.data.db.PlaceDao
import app.lifecache.data.db.PlaceEntity
import app.lifecache.data.db.SignalDao
import app.lifecache.data.source.DemoSource
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.synthetic.SyntheticGenerator
import kotlinx.coroutines.flow.toList
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DemoLoader @Inject constructor(
    private val signalDao: SignalDao,
    private val placeDao: PlaceDao,
    private val ingestStateDao: IngestStateDao,
    private val ingestor: Ingestor,
    private val pipeline: PipelineRepository,
    private val clock: Clock,
) {
    suspend fun load(): List<IngestProgress> {
        clear()
        val world = SyntheticGenerator(DEMO_SEED, clock, clock.zone()).generate()
        val range = TimeRange.ofDays(world.days.last(), world.days.size, clock.zone())
        val sources = SourceType.entries.map { DemoSource(it, world) }
        val progress = ingestor.ingest(sources, range, Provenance.DEMO).toList()
        placeDao.insertAll(
            world.places.map {
                PlaceEntity(
                    label = it.label, centerLat = it.lat, centerLon = it.lon, radiusM = it.radiusM,
                    visitCount = 0, labelSource = LabelSource.USER, provenance = Provenance.DEMO,
                )
            },
        )
        pipeline.run(DataMode.DEMO)
        return progress
    }

    suspend fun clear() {
        pipeline.clear(Provenance.DEMO)
        signalDao.clearByProvenance(Provenance.DEMO)
        placeDao.clearByProvenance(Provenance.DEMO)
        ingestStateDao.clearByProvenance(Provenance.DEMO)
    }

    companion object {
        const val DEMO_SEED = 26_11L
    }
}
