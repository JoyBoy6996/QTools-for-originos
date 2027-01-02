package com.qtools.originos

/** Delay AFTER a read, reserving more than half the observed history for scheduling jitter.
 * Never promises complete coverage if the command itself exceeds the ring-buffer span. */
internal object SamplingPolicy {
    const val RECOVERY_READS=3
    fun recoveryRemaining(previous:Int,overlapLost:Boolean):Int=
        if(overlapLost)RECOVERY_READS else (previous-1).coerceAtLeast(0)
    /** A long freeze makes the timestamp span look large but does not increase ring capacity.
     * Limit the scheduling budget to the median observed interval times buffer length. */
    fun effectiveSpanMs(times: List<Long>): Double {
        if (times.size < 2) return 0.0
        val intervals = LongArray(times.size - 1)
        var count = 0
        for (i in 1 until times.size) {
            val delta = times[i] - times[i - 1]
            if (delta > 0) intervals[count++] = delta
        }
        if (count == 0) return 0.0
        java.util.Arrays.sort(intervals, 0, count)
        val median = intervals[(count - 1) / 2]
        val observed = (times.last() - times.first()) / 1e6
        return minOf(observed, median.toDouble() * count / 1e6).coerceAtLeast(0.0)
    }
    fun delayMs(state: String, spanMs: Double, readMs: Long, overlapLost: Boolean): Long {
        if (state == "waiting_game" || state == "paused") return 400
        if (state == "unavailable") return if(overlapLost)100 else 350
        if (state == "searching") return 350
        if (state == "idle") return 200
        if (!spanMs.isFinite() || spanMs <= 0) return 150
        val budget = (spanMs * 0.45).toLong().coerceIn(80, 400)
        val delay = (budget - readMs.coerceAtLeast(0)).coerceIn(50, 400)
        return if (overlapLost) minOf(delay, 100) else delay
    }
}
