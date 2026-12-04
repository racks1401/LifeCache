package app.lifecache.core.di

import android.content.Context
import androidx.room.Room
import app.lifecache.core.time.Clock
import app.lifecache.core.time.SystemClock
import app.lifecache.data.db.ContradictionDao
import app.lifecache.data.db.EdgeDao
import app.lifecache.data.db.EventDao
import app.lifecache.data.db.FeedbackDao
import app.lifecache.data.db.IngestStateDao
import app.lifecache.data.db.LifeCacheDatabase
import app.lifecache.data.db.PlaceDao
import app.lifecache.data.db.SignalDao
import app.lifecache.data.db.PipelineDayDao
import app.lifecache.data.repo.Ingestor
import app.lifecache.data.repo.PipelineRepository
import app.lifecache.data.repo.ResourceEventText
import app.lifecache.domain.model.PipelineConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun clock(): Clock = SystemClock()

    @Provides @Singleton
    fun pipelineConfig(): PipelineConfig = PipelineConfig()

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): LifeCacheDatabase =
        Room.databaseBuilder(context, LifeCacheDatabase::class.java, LifeCacheDatabase.NAME).build()

    @Provides fun signalDao(db: LifeCacheDatabase): SignalDao = db.signalDao()
    @Provides fun ingestStateDao(db: LifeCacheDatabase): IngestStateDao = db.ingestStateDao()
    @Provides fun placeDao(db: LifeCacheDatabase): PlaceDao = db.placeDao()
    @Provides fun eventDao(db: LifeCacheDatabase): EventDao = db.eventDao()
    @Provides fun contradictionDao(db: LifeCacheDatabase): ContradictionDao = db.contradictionDao()
    @Provides fun edgeDao(db: LifeCacheDatabase): EdgeDao = db.edgeDao()
    @Provides fun feedbackDao(db: LifeCacheDatabase): FeedbackDao = db.feedbackDao()
    @Provides fun pipelineDayDao(db: LifeCacheDatabase): PipelineDayDao = db.pipelineDayDao()

    @Provides @Singleton
    fun pipelineRepository(db: LifeCacheDatabase, clock: Clock, config: PipelineConfig, text: ResourceEventText): PipelineRepository =
        PipelineRepository(db, clock, config, text)

    @Provides @Singleton
    fun ingestor(signalDao: SignalDao, stateDao: IngestStateDao, clock: Clock): Ingestor =
        Ingestor(signalDao, stateDao, clock)
}
