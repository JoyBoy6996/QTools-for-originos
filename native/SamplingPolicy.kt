package com.qtools.originos

/** Delay AFTER a read, reserving more than half the observed history for scheduling jitter.
 * Never promises complete coverage if the command itself exceeds the ring-buffer span. */
internal object SamplingPolicy {
    fun delayMs(state: String, spanMs: Double, readMs: Long, overlapLost: Boolean): Long {
        if (state == "waiting_game" || state == "paused") return 400
        if (state == "searching" || state == "unavailable") return 350
        if (state == "idle") return 200
        if (!spanMs.isFinite() || spanMs <= 0) return 150
        val budget = (spanMs * 0.45).toLong().coerceIn(80, 400)
        val delay = (budget - readMs.coerceAtLeast(0)).coerceIn(50, 400)
        return if (overlapLost) minOf(delay, 100) else delay
    }
}
