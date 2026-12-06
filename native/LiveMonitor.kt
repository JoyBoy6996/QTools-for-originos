package com.qstats.originos

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal data class MonitorSnapshot(
    val state: String,
    val packageName: String? = null,
    val layer: String? = null,
    val fps: Double? = null,
    val average: Double? = null,
    val minimum: Double? = null,
    val maximum: Double? = null,
    val low: Double? = null,
    val frames: Long = 0L,
    val gaps: Int = 0,
    val frameTimes: List<Double> = emptyList(),
    val error: String? = null
)

/** Samples in the privileged process, not the React Native event loop. */
internal class LiveMonitor(
    private val findLayers: (String) -> List<String>,
    private val readFrames: (String) -> List<Long>,
    private val initialDelayMs: Long = 8_000,
    private val intervalMs: Long = 500
) {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var task: ScheduledFuture<*>? = null
    private var generation = 0L
    @Volatile private var snapshot = MonitorSnapshot("stopped")

    @Synchronized fun start(packageName: String): MonitorSnapshot {
        check(task == null) { "Stop the current session first." }
        val token = ++generation
        val tracker = FrameTracker()
        var layer: String? = null
        var ticks = 0
        var stale = 0
        var failures = 0
        var latest = 0L
        snapshot = MonitorSnapshot("searching", packageName)
        task = executor.scheduleWithFixedDelay({
            try {
                ticks++
                if (layer == null || stale >= 4 || ticks % 20 == 0) {
                    val candidates = findLayers(packageName)
                    if (layer == null || layer !in candidates) {
                        val replacement = candidates.firstOrNull { readFrames(it).isNotEmpty() }
                        if (replacement != layer) {
                            tracker.resetLayer()
                            latest = 0L
                        }
                        layer = replacement
                    } else if (stale >= 4) {
                        // A recreated surface may coexist with the stale old layer.
                        val old = layer
                        val replacement = candidates.firstOrNull { candidate ->
                            candidate != old &&
                                (!old.orEmpty().contains("SurfaceView", true) || candidate.contains("SurfaceView", true)) &&
                                (readFrames(candidate).lastOrNull() ?: 0L) > latest
                        }
                        if (replacement != null) {
                            tracker.resetLayer()
                            layer = replacement
                            latest = 0L
                        }
                    }
                    stale = 0
                }
                val target = layer
                if (target == null) {
                    publish(token, tracker, packageName, null, "searching")
                } else {
                    val times = readFrames(target)
                    tracker.accept(times)
                    latest = maxOf(latest, times.lastOrNull() ?: 0L)
                    stale = if (times.isEmpty() || tracker.fps == 0.0) stale + 1 else 0
                    val state = when {
                        times.isEmpty() -> "unavailable"
                        tracker.fps == null -> "warming"
                        tracker.fps == 0.0 -> "idle"
                        else -> "monitoring"
                    }
                    publish(token, tracker, packageName, target, state)
                }
                failures = 0
            } catch (error: Exception) {
                if (!Thread.currentThread().isInterrupted) {
                    failures++
                    tracker.resetLayer()
                    layer = null
                    latest = 0L
                    publish(token, tracker, packageName, null, "unavailable", error.message ?: "Sampling failed")
                    if (failures >= 3) {
                        synchronized(this) {
                            if (token == generation) stopWithState("error")
                        }
                    }
                }
            }
        }, initialDelayMs, intervalMs, TimeUnit.MILLISECONDS)
        return snapshot
    }

    fun current(): MonitorSnapshot = snapshot

    @Synchronized fun stop(): MonitorSnapshot = stopWithState("stopped")

    private fun stopWithState(state: String): MonitorSnapshot {
        generation++
        task?.cancel(true)
        task = null
        snapshot = snapshot.copy(state = state, fps = null)
        return snapshot
    }

    @Synchronized fun close() {
        stopWithState("stopped")
        executor.shutdownNow()
    }

    @Synchronized private fun publish(token: Long, tracker: FrameTracker, pkg: String, layer: String?, state: String, error: String? = null) {
        if (token != generation) return
        snapshot = MonitorSnapshot(
            state, pkg, layer,
            if (state == "monitoring" || state == "idle") tracker.fps else null,
            tracker.average, tracker.minimum, tracker.maximum, tracker.low,
            tracker.frames, tracker.gaps, tracker.graph, error
        )
    }
}
