package com.qstats.originos

import kotlin.math.ceil
import java.util.ArrayDeque

/** One tracker per session; accessed only by the sampler thread. */
internal class FrameTracker {
    private var previous: Long? = null
    // SurfaceFlinger timestamps share a monotonic timeline across layers.
    private var watermark = 0L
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
    var overlapLosses = 0
        private set
    var layerChanges = 0
        private set
    val observedMs: Double get() = totalNs / 1e6
    val average: Double? get() = if (intervals == 0L) null else intervals * 1e9 / totalNs
    val low: Double? get() {
        if (recent.size < 100) return null
        val n = ceil(recent.size * 0.01).toInt()
        return 1e9 / recent.sortedDescending().take(n).average()
    }
    val graph: List<Double> get() = recent.toList().takeLast(120).map { it / 1e6 }

    fun resetLayer() {
        if (previous != null) { gaps++; layerChanges++ }
        previous = null
        fps = null
    }

    fun accept(raw: List<Long>) {
        val times = raw.filter { it > 0 && it != Long.MAX_VALUE }.distinct().sorted()
        if (times.isEmpty()) { fps = null; return }
        val old = previous
        if (old == null) {
            // Do not establish a new baseline behind an already measured timeline.
            if (times.last() >= watermark) {
                previous = times.last()
                watermark = times.last()
            }
            fps = null
            return
        }
        val fresh = times.filter { it > old }
        if (fresh.isEmpty()) { record(0.0); return }
        val lostOverlap = old !in times
        if (lostOverlap) {
            // Recover only intervals wholly inside the new buffer, never bridge the unknown gap.
            gaps++
            overlapLosses++
        }
        var last: Long = if (lostOverlap) fresh.first() else old
        val measured = if (lostOverlap) fresh.drop(1) else fresh
        previous = fresh.last()
        watermark = fresh.last()
        if (measured.isEmpty()) { fps = null; return }
        var duration = 0.0
        for (time in measured) {
            val delta = time - last
            duration += delta
            if (recent.size == 6000) recent.removeFirst()
            recent.addLast(delta)
            last = time
        }
        frames += measured.size
        intervals += measured.size
        totalNs += duration
        previous = last
        record(measured.size * 1e9 / duration)
    }

    private fun record(value: Double) {
        fps = value
        minimum = minimum?.let { minOf(it, value) } ?: value
        maximum = maximum?.let { maxOf(it, value) } ?: value
    }
}
