package com.bydmate.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DataLagStatsTest {

    @Test fun `nothing is reported before the window ends`() {
        val stats = DataLagStats(windowMs = 60_000L)
        assertNull(stats.record(driving = true, measuredAtMs = 0L, tickStartMs = 100L, tickEndMs = 300L))
        assertNull(stats.record(driving = true, measuredAtMs = 1_200L, tickStartMs = 1_300L, tickEndMs = 1_500L))
    }

    @Test fun `the window reports ticks, the largest gap, data age and wait`() {
        val stats = DataLagStats(windowMs = 3_000L)
        stats.record(driving = true, measuredAtMs = 0L, tickStartMs = 100L, tickEndMs = 300L)
        stats.petrolUpdated()
        stats.record(driving = true, measuredAtMs = 1_200L, tickStartMs = 1_700L, tickEndMs = 2_100L)
        stats.petrolUpdated()
        val summary = stats.record(driving = true, measuredAtMs = 3_000L, tickStartMs = 3_050L, tickEndMs = 3_400L)
        assertEquals(
            DataLagStats.Summary(ticks = 3, gapMaxMs = 1_800L, ageAvgMs = 533L, ageMaxMs = 900L, waitMaxMs = 500L, petrolUpdates = 2),
            summary,
        )
    }

    @Test fun `a new window starts empty after a report`() {
        val stats = DataLagStats(windowMs = 1_000L)
        stats.record(driving = true, measuredAtMs = 0L, tickStartMs = 0L, tickEndMs = 100L)
        stats.petrolUpdated()
        checkNotNull(stats.record(driving = true, measuredAtMs = 1_000L, tickStartMs = 1_000L, tickEndMs = 1_100L))
        assertNull(stats.record(driving = true, measuredAtMs = 2_000L, tickStartMs = 2_000L, tickEndMs = 2_050L))
        val next = stats.record(driving = true, measuredAtMs = 3_000L, tickStartMs = 3_010L, tickEndMs = 3_200L)
        // The gap from the last tick of the previous window still counts: it is real time without data.
        assertEquals(DataLagStats.Summary(ticks = 2, gapMaxMs = 1_000L, ageAvgMs = 125L, ageMaxMs = 200L, waitMaxMs = 10L, petrolUpdates = 0), next)
    }

    @Test fun `ticks while not driving are not counted and break the gap`() {
        val stats = DataLagStats(windowMs = 1_000L)
        stats.record(driving = true, measuredAtMs = 0L, tickStartMs = 0L, tickEndMs = 100L)
        assertNull(stats.record(driving = false, measuredAtMs = 5_000L, tickStartMs = 5_000L, tickEndMs = 5_100L))
        val summary = stats.record(driving = true, measuredAtMs = 10_000L, tickStartMs = 10_000L, tickEndMs = 10_300L)
        // A stop at a light is the 5 s parked cadence, not lag: no gap across it.
        assertEquals(DataLagStats.Summary(ticks = 2, gapMaxMs = 0L, ageAvgMs = 200L, ageMaxMs = 300L, waitMaxMs = 0L, petrolUpdates = 0), summary)
    }

    @Test fun `no driving means no report`() {
        val stats = DataLagStats(windowMs = 1_000L)
        repeat(5) { i ->
            assertNull(stats.record(driving = false, measuredAtMs = i * 5_000L, tickStartMs = i * 5_000L, tickEndMs = i * 5_000L + 50))
        }
    }
}
