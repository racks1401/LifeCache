package app.lifecache.core.time

import java.time.Instant
import java.time.ZoneId

/**
 * Time source for everything in LifeCache. Inject this instead of calling
 * System.currentTimeMillis() so the pipeline stays deterministic in tests.
 * Pure Kotlin (java.time only) so domain code can use it.
 */
interface Clock {
    fun nowMs(): Long
    fun zone(): ZoneId
    fun now(): Instant = Instant.ofEpochMilli(nowMs())
}

class SystemClock : Clock {
    override fun nowMs(): Long = System.currentTimeMillis()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}

class FixedClock(private val fixedMs: Long, private val zoneId: ZoneId) : Clock {
    override fun nowMs(): Long = fixedMs
    override fun zone(): ZoneId = zoneId
}
