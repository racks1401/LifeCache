package app.lifecache.data.db

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lifecache.core.time.FixedClock
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Signal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimeRange
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.pipeline.PipelineInput
import app.lifecache.domain.pipeline.PipelineRunner
import app.lifecache.data.repo.ResourceEventText
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class PerformanceTest {
    @Test fun oneBusyDayOfTwoThousandSignals() {
        val zone = ZoneId.of("Asia/Kolkata")
        val day = LocalDate.of(2026, 11, 26)
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val clock = FixedClock(start + 24 * 3_600_000L - 1, zone)
        val signals = (0 until 2_000).map { i ->
            val ms = start + i * 40_000L
            val location = i % 3 != 0
            Signal(
                i + 1L, if (location) SourceType.LOCATION else SourceType.APP_ACTIVITY, "p$i", SignalKind.OBSERVED, ms, null, zone.id,
                TimestampSource.SYSTEM_EVENT, listOf(TimeCandidate(ms, TimestampSource.SYSTEM_EVENT)),
                if (location) 12.84 + (i / 400) * 0.004 else null, if (location) 80.15 else null, if (location) 12.0 else null,
                "App ${i % 7}", null, null, "{}", Provenance.REAL, null, 0L,
            )
        }
        val runner = PipelineRunner(clock, PipelineConfig(), ResourceEventText(ApplicationProvider.getApplicationContext<Context>()))
        val t0 = System.nanoTime()
        val out = runner.runForRange(TimeRange.ofDay(day, zone), PipelineInput(signals, emptyList(), emptyMap(), Provenance.REAL))
        val ms = (System.nanoTime() - t0) / 1_000_000
        Log.i("LifeCachePerf", "pipeline 2000 signals ${ms}ms events=${out.trace.events} stages=${out.trace.stageMs}")
        assertTrue("took $ms ms", ms < 2_000)
    }
}
