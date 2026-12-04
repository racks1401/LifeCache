package app.lifecache.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        SignalEntity::class,
        SignalFtsEntity::class,
        EventEntity::class,
        EventSignalEntity::class,
        PlaceEntity::class,
        ContradictionEntity::class,
        EdgeEntity::class,
        FeedbackEntity::class,
        IngestStateEntity::class,
        PipelineDayEntity::class,
        EventFtsEntity::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
@TypeConverters(Converters::class)
abstract class LifeCacheDatabase : RoomDatabase() {
    abstract fun signalDao(): SignalDao
    abstract fun ingestStateDao(): IngestStateDao
    abstract fun placeDao(): PlaceDao
    abstract fun eventDao(): EventDao
    abstract fun contradictionDao(): ContradictionDao
    abstract fun edgeDao(): EdgeDao
    abstract fun feedbackDao(): FeedbackDao
    abstract fun pipelineDayDao(): PipelineDayDao

    companion object {
        const val NAME = "lifecache.db"
    }
}
