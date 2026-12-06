package com.qstats.originos

import kotlin.math.ceil
import java.util.ArrayDeque

/** One tracker per session; accessed only by the sampler thread. */
internal class FrameTracker {
    private var previous: Long? = null
    private val recent = ArrayDeque<Long>()
    var frames = 0L
        private set
    var intervals = 0L
        private set
    private var totalNs = 0.0
    var fps: Double? = null
        private set
    var minimum: Double? = null
        private set
    var maximum: Double? = null
        private set
    var gaps = 0
        private set
    val average: Double? get() = if (intervals == 0L) null else intervals * 1e9 / totalNs
    val low: Double? get() {
        if (recent.size < 100) return null
        val n = ceil(recent.size * 0.01).toInt()
        return 1e9 / recent.sortedDescending().take(n).average()
    }
    val graph: List<Double> get() = recent.toList().takeLast(120).map { it / 1e6 }

    fun resetLayer() {
        if (previous != null) gaps++
        previous = null
        fps = null
    }

    fun accept(raw: List<Long>) {
        val times = raw.filter { it > 0 && it != Long.MAX_VALUE }.distinct().sorted()
        if (times.isEmpty()) { fps = null; return }
        val old = previous
        if (old == null) { previous = times.last(); fps = null; return }
        val fresh = times.filter { it > old }
        if (fresh.isEmpty()) { record(0.0); return }
        if (old !in times) {
            // Ring buffer lost overlap: do not invent intervals across missing frames.
            gaps++
            previous = times.last()
            fps = null
            return
        }
        var last: Long = old
        var duration = 0.0
        for (time in fresh) {
            val delta = time - last
            duration += delta
            if (recent.size == 6000) recent.removeFirst()
            recent.addLast(delta)
            last = time
        }
        frames += fresh.size
        intervals += fresh.size
        totalNs += duration
        previous = last
        record(fresh.size * 1e9 / duration)
    }

    private fun record(value: Double) {
        fps = value
        minimum = minimum?.let { minOf(it, value) } ?: value
        maximum = maximum?.let { maxOf(it, value) } ?: value
    }
}
