package com.qstats.originos

/** Only the app-process checkpoint worker calls this journal. No database work in the FPS sampler. */
internal data class HistorySample(val pkg: String, val segment: Int, val frames: Long,
    val observedMs: Double, val fps: Double?, val summary: String)
internal data class HistoryPoint(val ms: Double, val fps: Double)
internal data class HistoryEntry(val id: String, val pkg: String, val segment: Int,
    val startedAt: Long, val updatedAt: Long, val status: String, val sample: HistorySample,
    val points: List<HistoryPoint>)

internal class HistoryJournal(private val write: (HistoryEntry) -> Unit,
    private val flushMs: Long = 5000, private val pointMs: Double = 2000.0) {
    private var runId = ""
    private var current: HistoryEntry? = null
    private var lastWrite = Long.MIN_VALUE
    private var finalizedThrough = -1

    fun begin(id: String) {
        try { finish("interrupted") } finally {
            current = null
            lastWrite = Long.MIN_VALUE
            runId = id
            finalizedThrough = -1
        }
    }

    fun accept(sample: HistorySample, wall: Long, clock: Long, terminal: String? = null) {
        if (runId.isEmpty() || sample.frames <= 0 || !sample.observedMs.isFinite() || sample.observedMs <= 0 ||
            sample.segment <= finalizedThrough) return
        val old = current
        if (old != null && old.segment != sample.segment) {
            if (sample.segment < old.segment) return
            finish("switched")
        }
        var entry = current ?: HistoryEntry("$runId:${sample.segment}", sample.pkg, sample.segment,
            wall, wall, "recording", sample, emptyList())
        if (sample.frames < entry.sample.frames || sample.observedMs < entry.sample.observedMs || sample.pkg != entry.pkg) return
        val fps = sample.fps
        val points = entry.points
        val addPoint = fps != null && fps.isFinite() && fps > 0 &&
            (points.isEmpty() || sample.observedMs - points.last().ms >= pointMs)
        entry = entry.copy(updatedAt = maxOf(entry.updatedAt, wall), sample = sample,
            points = if (addPoint) (points + HistoryPoint(sample.observedMs, fps!!)).takeLast(720) else points)
        val first = current == null
        current = entry
        if (terminal != null) finish(terminal)
        else if (first || lastWrite == Long.MIN_VALUE || clock - lastWrite >= flushMs) {
            write(entry)
            lastWrite = clock
        }
    }

    fun finish(status: String) {
        val entry = current ?: return
        write(entry.copy(status = status))
        finalizedThrough = maxOf(finalizedThrough, entry.segment)
        current = null
        lastWrite = Long.MIN_VALUE
    }
}
