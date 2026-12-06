package com.qstats.originos

import java.util.ArrayDeque
import java.util.TreeMap
import java.util.UUID
import kotlin.math.ceil

internal data class RecordingPoint(val ms: Double, val fps: Double, val count: Long, val observedMs: Double)
internal data class RecordingSnapshot(val id: String, val pkg: String, val apps: List<String>,
    val startedAt: Long, val updatedAt: Long, val elapsedMs: Long, val durationMinutes: Int,
    val active: Boolean, val status: String, val frames: Long, val observedMs: Double,
    val average: Double?, val minimum: Double?, val maximum: Double?, val low: Double?,
    val points: List<RecordingPoint>, val frameTimes: List<Double>, val bucketMs: Long)

/** Independent user-initiated recorder. Uses the existing sampler's accepted intervals only. */
internal class RecordingEngine(private val clock: () -> Long = System::nanoTime,
    private val wall: () -> Long = System::currentTimeMillis, private val capacity: Int = 240) {
    private data class Bucket(val frames: Long, val ns: Double)
    private var id = ""
    private var pkg = ""
    private val apps = linkedSetOf<String>()
    private var start = 0L
    private var startWall = 0L
    private var end = 0L
    private var minutes = 0
    @Volatile var active = false
        private set
    private var status = "completed"
    private var last = 0L
    private var frames = 0L
    private var total = 0.0
    private var minimum: Double? = null
    private var maximum: Double? = null
    private val recent = ArrayDeque<Long>()
    private val counts = TreeMap<Long, Int>()
    private val bins = TreeMap<Long, Bucket>()
    private var widthNs = 1_000_000_000L
    init { require(capacity >= 2) }

    @Synchronized fun clear() { active = false; id = "" }

    @Synchronized fun start(packageName: String?, duration: Int): RecordingSnapshot {
        require(duration in setOf(0,5,10,15,20))
        check(!active) { "Recording already active" }
        id = UUID.randomUUID().toString()
        pkg = packageName.orEmpty()
        apps.clear()
        start = clock(); startWall = wall(); end = start; minutes = duration
        last = start; frames = 0; total = 0.0; minimum = null; maximum = null
        recent.clear(); counts.clear(); bins.clear(); widthNs = 1_000_000_000L
        status = "recording"; active = true
        return snapshot()!!
    }

    private fun deadline(): Long = if (minutes == 0) Long.MAX_VALUE else start + minutes * 60_000_000_000L
    private fun expire(now: Long) {
        if (active && now >= deadline()) { end = deadline(); active = false; status = "completed" }
    }

    @Synchronized fun accept(packageName: String, from: Long, to: Long) {
        // Ignore pre-start, overlapping, unknown-gap and post-deadline intervals.
        if (!active) return
        if (from >= start && from >= last && to > from && to <= deadline() && to <= clock()) {
            if (pkg.isBlank()) pkg = packageName
            apps.add(packageName)
            last = to
            val delta = to - from
            frames++; total += delta
            val fps = 1e9 / delta
            minimum = minimum?.let { minOf(it, fps) } ?: fps
            maximum = maximum?.let { maxOf(it, fps) } ?: fps
            if (recent.size == 6000) {
                val old = recent.removeFirst(); val n = counts.getValue(old)
                if (n == 1) counts.remove(old) else counts[old] = n - 1
            }
            recent.addLast(delta); counts[delta] = (counts[delta] ?: 0) + 1
            // Coarsen the entire timeline, never discard its beginning.
            while ((to - start) / widthNs >= capacity) {
                val merged = TreeMap<Long, Bucket>()
                for ((key, value) in bins) {
                    val index = key / 2
                    val old = merged[index] ?: Bucket(0,0.0)
                    merged[index] = Bucket(old.frames + value.frames, old.ns + value.ns)
                }
                bins.clear(); bins.putAll(merged); widthNs *= 2
            }
            val index = (to - start) / widthNs
            val old = bins[index] ?: Bucket(0,0.0)
            bins[index] = Bucket(old.frames + 1, old.ns + delta)
        }
    }

    @Synchronized fun stop(reason: String = "completed"): RecordingSnapshot? {
        if (active) {
            end = minOf(clock(), deadline()); active = false; status = reason
        }
        return snapshot()
    }

    @Synchronized fun snapshot(): RecordingSnapshot? {
        if (id.isEmpty()) return null
        val now = clock()
        expire(now)
        val elapsed = ((if (active) now else end) - start).coerceAtLeast(0) / 1_000_000
        val low = if (recent.size < 100) null else {
            val n = ceil(recent.size * .01).toInt()
            var remaining = n
            var sum = 0.0
            for ((delta,count) in counts.descendingMap()) {
                val used = minOf(count,remaining); sum += delta.toDouble() * used; remaining -= used
                if (remaining == 0) break
            }
            n * 1e9 / sum
        }
        return RecordingSnapshot(id, pkg.ifBlank { "android" }, apps.toList(), startWall, startWall + elapsed,
            elapsed, minutes, active, status, frames, total / 1e6,
            if (frames > 0) frames * 1e9 / total else null, minimum, maximum, low,
            bins.map { (key,value) -> RecordingPoint(minOf(elapsed.toDouble(), (key + .5) * widthNs / 1e6),
                value.frames * 1e9 / value.ns, value.frames, value.ns / 1e6) },
            recent.toList().takeLast(120).map { it / 1e6 }, widthNs / 1_000_000)
    }
}
