package app.lifecache.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LifeCacheDatabase::class.java)

    @Test fun migrateOneToTwoKeepsSignals() {
        helper.createDatabase(NAME, 1).apply {
            execSQL(
                "INSERT INTO signals (sourceType, externalId, kind, startMs, zoneId, timeSource, timeCandidates, title, metaJson, provenance, ingestedAtMs) " +
                    "VALUES ('PHOTO', 'x', 'OBSERVED', 1, 'UTC', 'EXIF_OFFSET', '[]', 't', '{}', 'REAL', 0)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(NAME, 2, true)
        db.query("SELECT COUNT(*) FROM signals").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM pipeline_days").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
    }

    @Test fun migrateTwoToThreeKeepsSignalsAndAddsSearch() {
        helper.createDatabase(NAME_3, 2).apply {
            execSQL(
                "INSERT INTO signals (sourceType, externalId, kind, startMs, zoneId, timeSource, timeCandidates, title, metaJson, provenance, ingestedAtMs) " +
                    "VALUES ('PHOTO', 'x', 'OBSERVED', 1, 'UTC', 'EXIF_OFFSET', '[]', 't', '{}', 'REAL', 0)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(NAME_3, 3, true)
        db.query("SELECT COUNT(*) FROM signals").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM event_fts").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
    }

    companion object {
        private const val NAME_3 = "migration-test-3"
        private const val NAME = "migration-test"
    }
}
