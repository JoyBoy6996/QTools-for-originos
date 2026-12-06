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
    val error: String? = null,
    val overlapLosses: Int = 0,
    val layerChanges: Int = 0,
    val bufferFrames: Int = 0,
    val maxReadMs: Long = 0,
    val elapsedMs: Long = 0,
    val observedMs: Double = 0.0,
    val automatic: Boolean = false,
    val foregroundPackage: String? = null,
    val gameSwitches: Int = 0,
    val lastRenderingLayer: String? = null,
    val sampledAtNs: Long = 0L
)

/** Samples in the privileged process, not the React Native event loop. */
internal class LiveMonitor(
    private val findLayers: (String) -> List<String>,
    private val readFrames: (String) -> List<Long>,
    private val initialDelayMs: Long = 8_000,
    private val intervalMs: Long = 200,
    private val foregroundProbe: (() -> String?)? = null,
    private val foregroundIntervalMs: Long = 750
) {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val foregroundExecutor = Executors.newSingleThreadScheduledExecutor()
    private var foregroundTask: ScheduledFuture<*>? = null
    private var task: ScheduledFuture<*>? = null
    private var generation = 0L
    private var startedNs = 0L
    private val completed = java.util.ArrayDeque<MonitorSnapshot>()
    @Volatile private var snapshot = MonitorSnapshot("stopped")

    @Synchronized fun start(packageName: String): MonitorSnapshot = startSession(packageName, null)

    @Synchronized fun startAuto(gamePackages: Set<String>): MonitorSnapshot {
        require(gamePackages.isNotEmpty()) { "No games found. Select an app to add to automatic monitoring." }
        check(foregroundProbe != null) { "Foreground detection unavailable" }
        return startSession(null, gamePackages.toSet())
    }

    private fun startSession(packageName: String?, autoGames: Set<String>?): MonitorSnapshot {
        check(task == null) { "Stop the current session first." }
        val token = ++generation
        startedNs = System.nanoTime()
        completed.clear()
        var tracker = FrameTracker()
        var selectedPackage = packageName
        val automatic = autoGames != null
        val gate = ForegroundGate()
        var foreground: String? = null
        var lastEpoch = Long.MIN_VALUE
        var gameSwitches = 0
        var layer: String? = null
        var lastRenderingLayer: String? = null
        var ticks = 0
        var stale = 0
        var failures = 0
        var latest = 0L
        var bufferFrames = 0
        var maxReadMs = 0L
        snapshot = MonitorSnapshot(if (automatic) "waiting_game" else "searching", packageName, automatic = automatic)
        if (foregroundProbe != null) {
            foregroundTask = foregroundExecutor.scheduleWithFixedDelay({
                val probeStart = System.nanoTime()
                val found = try { foregroundProbe?.invoke() } catch (_: Exception) { null }
                val now = System.nanoTime()
                // Slow probes cannot establish a fresh foreground observation.
                gate.update(if (now - probeStart <= 2_000_000_000L) found else null, now)
            }, 0, foregroundIntervalMs, TimeUnit.MILLISECONDS)
        }
        fun publishCurrent(state: String, error: String? = null) {
            publish(token, tracker, selectedPackage, layer, state, error, bufferFrames, maxReadMs,
                automatic, foreground, gameSwitches, lastRenderingLayer)
        }
        task = executor.scheduleWithFixedDelay({
            try {
                if (!automatic && foregroundProbe != null) foreground = gate.current(System.nanoTime()).packageName
                if (automatic) {
                    val reading = gate.current(System.nanoTime())
                    foreground = reading.packageName
                    val eligible = foreground?.takeIf { it in autoGames.orEmpty() }
                    if (reading.epoch != lastEpoch || (eligible != null && eligible != selectedPackage)) {
                        tracker.resetLayer()
                        layer = null
                        latest = 0L
                        stale = 0
                        lastEpoch = reading.epoch
                    }
                    if (eligible == null) {
                        publishCurrent(if (selectedPackage == null) "waiting_game" else "paused")
                        return@scheduleWithFixedDelay
                    }
                    if (selectedPackage != eligible) {
                        if (selectedPackage != null) {
                            archiveSegment(token, gameSwitches)
                            gameSwitches++
                        }
                        selectedPackage = eligible
                        tracker = FrameTracker()
                        lastRenderingLayer = null
                        bufferFrames = 0
                        maxReadMs = 0L
                        ticks = 0
                    }
                }
                val pkg = selectedPackage ?: return@scheduleWithFixedDelay
                ticks++
                if (layer == null || stale >= 4 || ticks % 20 == 0) {
                    val candidates = findLayers(pkg)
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
                    publishCurrent("searching")
                } else {
                    val readStart = System.nanoTime()
                    val times = readFrames(target)
                    maxReadMs = maxOf(maxReadMs, (System.nanoTime() - readStart) / 1_000_000)
                    bufferFrames = maxOf(bufferFrames, times.size)
                    if (automatic) {
                        val latestReading = gate.current(System.nanoTime())
                        if (latestReading.epoch != lastEpoch || latestReading.packageName != pkg) {
                            tracker.resetLayer()
                            layer = null
                            foreground = latestReading.packageName
                            publishCurrent("paused")
                            return@scheduleWithFixedDelay
                        }
                    }
                    if (!automatic && foregroundProbe != null) foreground = gate.current(System.nanoTime()).packageName
                    tracker.accept(times)
                    if (tracker.fps != null && tracker.fps != 0.0) lastRenderingLayer = target
                    latest = maxOf(latest, times.lastOrNull() ?: 0L)
                    stale = if (times.isEmpty() || tracker.fps == null || tracker.fps == 0.0) stale + 1 else 0
                    val state = when {
                        times.isEmpty() -> "unavailable"
                        tracker.fps == null -> "warming"
                        tracker.fps == 0.0 -> "idle"
                        else -> "monitoring"
                    }
                    publishCurrent(state)
                }
                failures = 0
            } catch (error: Exception) {
                if (!Thread.currentThread().isInterrupted) {
                    failures++
                    tracker.resetLayer()
                    layer = null
                    latest = 0L
                    publishCurrent("unavailable", error.message ?: "Sampling failed")
                    if (failures >= 3) {
                        synchronized(this) {
                            if (token == generation) stopWithState("error")
                        }
                    }
                }
            }
        }, if (automatic) 0L else initialDelayMs, intervalMs, TimeUnit.MILLISECONDS)
        return snapshot
    }

    fun current(): MonitorSnapshot = snapshot

    @Synchronized private fun archiveSegment(token: Long, segment: Int) {
        if (token != generation || snapshot.gameSwitches != segment || snapshot.frames <= 0) return
        if (completed.size >= 64) completed.removeFirst()
        completed.addLast(snapshot.copy(fps = null))
    }

    @Synchronized fun completedSince(after: Int, before: Int): List<MonitorSnapshot> =
        completed.filter { it.gameSwitches > after && it.gameSwitches < before }

    @Synchronized fun stop(): MonitorSnapshot = stopWithState("stopped")

    private fun stopWithState(state: String): MonitorSnapshot {
        val elapsed = if (task != null) (System.nanoTime() - startedNs) / 1_000_000 else snapshot.elapsedMs
        generation++
        foregroundTask?.cancel(true)
        foregroundTask = null
        task?.cancel(true)
        task = null
        snapshot = snapshot.copy(state = state, fps = null, elapsedMs = elapsed)
        return snapshot
    }

    @Synchronized fun close() {
        stopWithState("stopped")
        executor.shutdownNow()
        foregroundExecutor.shutdownNow()
    }

    @Synchronized private fun publish(token: Long, tracker: FrameTracker, pkg: String?, layer: String?, state: String, error: String? = null, bufferFrames: Int = 0, maxReadMs: Long = 0, automatic: Boolean = false, foreground: String? = null, gameSwitches: Int = 0, lastRenderingLayer: String? = null) {
        if (token != generation) return
        snapshot = MonitorSnapshot(
            state, pkg, layer,
            if (state == "monitoring" || state == "idle") tracker.fps else null,
            tracker.average, tracker.minimum, tracker.maximum, tracker.low,
            tracker.frames, tracker.gaps, tracker.graph, error,
            tracker.overlapLosses, tracker.layerChanges, bufferFrames, maxReadMs,
            (System.nanoTime() - startedNs) / 1_000_000, tracker.observedMs, automatic, foreground, gameSwitches, lastRenderingLayer, System.nanoTime()
        )
    }
}
