package com.bydmate.app.service

/**
 * How fresh the widget's values are while driving, summed up once per [windowMs] for the trace.
 *
 * Per data sample (times from `SystemClock.elapsedRealtime`): `measuredAtMs` is when the read
 * started, `tickStartMs` when the service began to process it, `tickEndMs` when it had published
 * every value the widget shows. Only ticks while the car moves count: standing still uses the 5 s
 * cadence on purpose, so a gap across a stop is not lag. Petrol litres reach the widget on their
 * own path, so the widget reports each new value through [petrolUpdated].
 */
internal class DataLagStats(private val windowMs: Long = 60_000L) {

    /**
     * One window. [gapMaxMs]: the longest time between two driving samples. [ageAvgMs] /
     * [ageMaxMs]: how old a sample was when the widget had all its values. [waitMaxMs]: the
     * longest read + wait before processing began. [petrolUpdates]: new petrol figures shown.
     */
    data class Summary(
        val ticks: Int,
        val gapMaxMs: Long,
        val ageAvgMs: Long,
        val ageMaxMs: Long,
        val waitMaxMs: Long,
        val petrolUpdates: Int,
    )

    private var windowStartMs: Long? = null
    private var previousMeasuredAtMs: Long? = null
    private var ticks = 0
    private var gapMaxMs = 0L
    private var ageSumMs = 0L
    private var ageMaxMs = 0L
    private var waitMaxMs = 0L
    private var petrolUpdates = 0

    @Synchronized
    fun petrolUpdated() {
        petrolUpdates++
    }

    /** Records one processed sample; returns the window's [Summary] once it is complete. */
    @Synchronized
    fun record(driving: Boolean, measuredAtMs: Long, tickStartMs: Long, tickEndMs: Long): Summary? {
        if (!driving) {
            previousMeasuredAtMs = null
            return null
        }
        val start = windowStartMs ?: tickEndMs.also { windowStartMs = it }
        previousMeasuredAtMs?.let { gapMaxMs = maxOf(gapMaxMs, measuredAtMs - it) }
        previousMeasuredAtMs = measuredAtMs
        val age = tickEndMs - measuredAtMs
        ticks++
        ageSumMs += age
        ageMaxMs = maxOf(ageMaxMs, age)
        waitMaxMs = maxOf(waitMaxMs, tickStartMs - measuredAtMs)
        if (tickEndMs - start < windowMs) return null
        val summary = Summary(ticks, gapMaxMs, ageSumMs / ticks, ageMaxMs, waitMaxMs, petrolUpdates)
        windowStartMs = null
        ticks = 0
        gapMaxMs = 0L
        ageSumMs = 0L
        ageMaxMs = 0L
        waitMaxMs = 0L
        petrolUpdates = 0
        return summary
    }
}
