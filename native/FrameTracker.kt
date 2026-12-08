package com.qtools.originos

import kotlin.math.ceil
import java.util.ArrayDeque
import java.util.TreeMap

/** One tracker per session; accessed only by the sampler thread. */
internal class FrameTracker {
    private var previous: Long? = null
    // SurfaceFlinger timestamps share a monotonic timeline across layers.
    private var watermark = 0L
    private val recent = ArrayDeque<Long>()
    private val counts = TreeMap<Long, Int>()
    var idleSamples = 0L
        private set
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
        var remaining = n
        var sum = 0.0
        for ((delta, count) in counts.descendingMap()) {
            val used = minOf(remaining, count)
            sum += delta.toDouble() * used
            remaining -= used
            if (remaining == 0) break
        }
        return n * 1e9 / sum
    }
    val graph: List<Double> get() {
        val result = ArrayList<Double>(minOf(recent.size, 120))
        val iterator = recent.descendingIterator()
        while (iterator.hasNext() && result.size < 120) result.add(iterator.next() / 1e6)
        result.reverse()
        return result
    }

    fun resetLayer() {
        if (previous != null) { gaps++; layerChanges++ }
        previous = null
        fps = null
    }

    fun accept(raw: List<Long>, onInterval: ((Long, Long) -> Unit)? = null) {
        // The service already supplies sorted distinct timestamps. Preserve the
        // defensive fallback for injected tests and noncanonical providers.
        var canonical=true
        var lastRaw=0L
        for(time in raw){if(time<=lastRaw||time==Long.MAX_VALUE){canonical=false;break};lastRaw=time}
        val times=if(canonical)raw else raw.filter { it > 0 && it != Long.MAX_VALUE }.distinct().sorted()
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
        if (fresh.isEmpty()) { fps = 0.0; idleSamples++; return }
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
            onInterval?.invoke(last, time)
            duration += delta
            if (recent.size == 6000) {
                val removed = recent.removeFirst()
                val count = counts.getValue(removed)
                if (count == 1) counts.remove(removed) else counts[removed] = count - 1
            }
            recent.addLast(delta)
            counts[delta] = (counts[delta] ?: 0) + 1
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
