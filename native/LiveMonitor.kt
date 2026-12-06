package com.qstats.originos

import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Samples in the privileged process, not the React Native event loop. */
internal class LiveMonitor(
    private val findLayers: (String) -> List<String>,
    private val readFrames: (String) -> List<Long>
) {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var task: ScheduledFuture<*>? = null
    private var generation = 0L
    @Volatile private var snapshot = JSONObject().put("state", "stopped").toString()

    @Synchronized fun start(packageName: String): String {
        check(task == null) { "Stop the current session first." }
        val token = ++generation
        val tracker = FrameTracker()
        var layer: String? = null
        var ticks = 0
        var stale = 0
        var failures = 0
        var latest = 0L
        snapshot = JSONObject().put("state", "searching").put("packageName", packageName).toString()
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
        }, 8_000, 500, TimeUnit.MILLISECONDS)
        return snapshot
    }

    fun current(): String = snapshot

    @Synchronized fun stop(): String = stopWithState("stopped")

    private fun stopWithState(state: String): String {
        generation++
        task?.cancel(true)
        task = null
        snapshot = JSONObject(snapshot).put("state", state).put("fps", JSONObject.NULL).toString()
        return snapshot
    }

    @Synchronized private fun publish(token: Long, tracker: FrameTracker, pkg: String, layer: String?, state: String, error: String? = null) {
        if (token != generation) return
        snapshot = JSONObject()
            .put("state", state)
            .put("packageName", pkg)
            .put("layer", layer ?: JSONObject.NULL)
            .put("fps", if (state == "monitoring" || state == "idle") tracker.fps ?: JSONObject.NULL else JSONObject.NULL)
            .put("average", tracker.average ?: JSONObject.NULL)
            .put("minimum", tracker.minimum ?: JSONObject.NULL)
            .put("maximum", tracker.maximum ?: JSONObject.NULL)
            .put("low", tracker.low ?: JSONObject.NULL)
            .put("frames", tracker.frames)
            .put("gaps", tracker.gaps)
            .put("frameTimes", JSONArray(tracker.graph))
            .put("error", error ?: JSONObject.NULL)
            .toString()
    }
}
