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
    private var cachedAt=-1L
    private var cachedLow:Double?=null
    val low: Double? get() {
        if(cachedAt==intervals)return cachedLow
        cachedAt=intervals
        cachedLow=computeLow()
        return cachedLow
    }
    private var low5At=-1L
    private var cachedLow5:Double?=null
    val low5:Double? get(){if(low5At!=intervals){low5At=intervals;cachedLow5=computeLow(.05)};return cachedLow5}
    private fun computeLow(fraction:Double=.01):Double? {
        if (recent.size < 100) return null
        val n = ceil(recent.size * fraction).toInt()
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
    private var graphAt=-1L
    private var cachedGraph:List<Double> = emptyList()
    val graph: List<Double> get() {
        if(graphAt==intervals)return cachedGraph
        graphAt=intervals
        cachedGraph=computeGraph()
        return cachedGraph
    }
    private fun computeGraph():List<Double> {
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

    fun accept(raw: List<Long>, onInterval: ((Long, Long) -> Unit)? = null) =
        acceptInternal(raw, null, onInterval)

    /** Only use history proven to belong to the current foreground epoch.
     * Never bridge a previous layer/epoch or count the same presentation twice. */
    fun acceptForeground(raw: List<Long>, since: Long, onInterval: ((Long, Long) -> Unit)? = null) =
        acceptInternal(raw, since, onInterval)

    private fun acceptInternal(raw: List<Long>, since: Long?, onInterval: ((Long, Long) -> Unit)?) {
        // The service already supplies sorted distinct timestamps. Preserve the
        // defensive fallback for injected tests and noncanonical providers.
        var canonical=true
        var lastRaw=0L
        for(time in raw){if(time<=lastRaw||time==Long.MAX_VALUE){canonical=false;break};lastRaw=time}
        val sorted=if(canonical)raw else raw.filter { it > 0 && it != Long.MAX_VALUE }.distinct().sorted()
        val times=if(since!=null) sorted.dropWhile { it < since } else sorted
        if (times.isEmpty()) { fps = null; return }
        var old = previous
        if (old == null && since != null) {
            // Initial history is safe only inside the confirmed epoch and above the watermark.
            old = times.firstOrNull { it > watermark }
            if (old != null) {
                previous = old; watermark = old
                if (old == times.last()) { fps = null; return }
            }
        }
        if (old == null) {
            if (since != null) { fps = null; return }
            // Do not establish a new baseline behind an already measured timeline.
            if (times.last() >= watermark) {
                previous = times.last()
                watermark = times.last()
            }
            fps = null
            return
        }
        val match=times.binarySearch(old)
        val first=if(match>=0)match+1 else -match-1
        if(first>=times.size){fps=0.0;idleSamples++;return}
        val lostOverlap=match<0
        if (lostOverlap) {
            // Recover only intervals wholly inside the new buffer, never bridge the unknown gap.
            gaps++
            overlapLosses++
        }
        var last=if(lostOverlap)times[first]else old
        val begin=if(lostOverlap)first+1 else first
        val count=times.size-begin
        previous=times.last();watermark=times.last()
        if(count==0){fps=null;return}
        var duration=0.0
        for(i in begin until times.size){
            val time=times[i]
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
        frames += count
        intervals += count
        totalNs += duration
        previous = last
        record(count * 1e9 / duration)
    }

    private fun record(value: Double) {
        fps = value
        minimum = minimum?.let { minOf(it, value) } ?: value
        maximum = maximum?.let { maxOf(it, value) } ?: value
    }
}
