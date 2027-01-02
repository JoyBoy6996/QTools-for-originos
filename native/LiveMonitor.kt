package com.qtools.originos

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
    val sampledAtNs: Long = 0L,
    val readCount: Long = 0,
    val meanReadMs: Double = 0.0,
    val bufferSpanMs: Double = 0.0,
    val nextDelayMs: Long = 0,
    val idleSamples: Long = 0,
    val slowReads: Long = 0,
    val focusedPackage: String? = foregroundPackage,
    val low5:Double?=null,
    val foregroundEpoch:Long=Long.MIN_VALUE
)

/** Samples in the privileged process, not the React Native event loop. */
internal class LiveMonitor(
    private val findLayers: (String) -> List<String>,
    private val readFrames: (String) -> List<Long>,
    private val initialDelayMs: Long = 8_000,
    private val intervalMs: Long = 200,
    private val foregroundProbe: (() -> String?)? = null,
    private val foregroundIntervalMs: Long = 750,
    private val adaptive: Boolean = intervalMs == 200L,
    private val recordingClock: () -> Long = System::nanoTime,
    private val windowProbe: (() -> ForegroundObservation)? = null
) {
    private val hasForegroundProbe = foregroundProbe != null || windowProbe != null
    private val recorder = RecordingEngine(timerClock = recordingClock, fineDetail=true)
    @Synchronized fun recordingStart(minutes: Int): RecordingSnapshot {
        check(task != null) { "Start FPS monitoring first" }
        val current = current()
        val target = current.packageName.takeUnless { current.automatic && current.foregroundPackage != it }
        return recorder.start(target, minutes)
    }
    fun recordingStop(): RecordingSnapshot? = recorder.stop()
    fun recordingSnapshot(): RecordingSnapshot? = recorder.snapshot()
    fun recordingDetail(id:String,from:Int,until:Int)=recorder.detail(id,from,until)
    fun acknowledgeRecordingDetail(id:String,until:Int)=recorder.acknowledgeDetail(id,until)
    private val executor = java.util.concurrent.ScheduledThreadPoolExecutor(1).apply{removeOnCancelPolicy=true}
    private val foregroundExecutor = java.util.concurrent.ScheduledThreadPoolExecutor(1).apply{removeOnCancelPolicy=true}
    private var foregroundTask: ScheduledFuture<*>? = null
    private var task: ScheduledFuture<*>? = null
    @Volatile private var generation = 0L
    private var startedNs = 0L
    private val completed = java.util.ArrayDeque<MonitorSnapshot>()
    @Volatile private var snapshot = MonitorSnapshot("stopped")
    @Volatile private var activeGate: ForegroundGate? = null

    @Synchronized fun start(packageName: String): MonitorSnapshot = startSession(packageName, null)

    @Synchronized fun startAuto(gamePackages: Set<String>): MonitorSnapshot {
        require(gamePackages.isNotEmpty()) { "No games found. Select an app to add to automatic monitoring." }
        check(hasForegroundProbe) { "Foreground detection unavailable" }
        return startSession(null, gamePackages.toSet())
    }

    @Synchronized fun startSystem(): MonitorSnapshot {
        check(hasForegroundProbe) { "Foreground detection unavailable" }
        return startSession(null, emptySet(), true)
    }

    private fun startSession(packageName: String?, autoGames: Set<String>?, systemWide: Boolean = false): MonitorSnapshot {
        check(task == null) { "Stop the current session first." }
        val token = ++generation
        startedNs = System.nanoTime()
        completed.clear()
        recorder.clear()
        var tracker = FrameTracker()
        var selectedPackage = packageName
        val automatic = autoGames != null
        val gate = ForegroundGate()
        activeGate = gate
        var foreground: String? = null
        var focused: String? = null
        var manualBlocked = false
        var lastEpoch = Long.MIN_VALUE
        var publishedEpoch = Long.MIN_VALUE
        var foregroundSince = 0L
        var gameSwitches = 0
        var layer: String? = null
        var lastRenderingLayer: String? = null
        var lastLayerRefresh=0L
        var stale = 0
        var failures = 0
        var latest = 0L
        var bufferFrames = 0
        var maxReadMs = 0L
        var readCount = 0L
        var totalReadMs = 0.0
        var bufferSpanMs = 0.0
        var schedulingSpanMs = 0.0
        var slowReads = 0L
        var nextDelay = intervalMs
        var tickStart = 0L
        var overlapBefore = 0
        var recoveryReads = 0
        fun read(name: String): List<Long> {
            val start = System.nanoTime()
            val values = try{readFrames(name)}catch(e:Exception){
                if(token==generation)recorder.noteRead((System.nanoTime()-start)/1e6,false,0.0)
                throw e
            }
            val cost = (System.nanoTime() - start) / 1_000_000.0
            readCount++
            totalReadMs += cost
            maxReadMs = maxOf(maxReadMs, cost.toLong())
            bufferFrames = maxOf(bufferFrames, values.size)
            val span = if (values.size > 1) (values.last() - values.first()) / 1e6 else 0.0
            if (span > 0) {
                bufferSpanMs = span
                schedulingSpanMs = SamplingPolicy.effectiveSpanMs(values)
                if (cost >= span) slowReads++
            }
            if(token==generation)recorder.noteRead(cost,true,span)
            return values
        }
        snapshot = MonitorSnapshot(if (automatic) "waiting_game" else "searching", packageName, automatic = automatic)
        fun publishCurrent(state: String, error: String? = null) {
            val overlapLost=tracker.overlapLosses>overlapBefore
            if(token==generation&&overlapLost)recorder.noteOverlapLoss(tracker.overlapLosses-overlapBefore)
            recoveryReads=if(state=="monitoring"||state=="warming"||state=="unavailable")SamplingPolicy.recoveryRemaining(recoveryReads,overlapLost)else 0
            nextDelay = if (adaptive) SamplingPolicy.delayMs(state, schedulingSpanMs,
                (System.nanoTime() - tickStart) / 1_000_000, recoveryReads>0) else intervalMs
            publish(token, tracker, selectedPackage, layer, state, error, bufferFrames, maxReadMs,
                automatic, foreground, gameSwitches, lastRenderingLayer, readCount,
                if (readCount == 0L) 0.0 else totalReadMs / readCount, bufferSpanMs, nextDelay, slowReads, focused, publishedEpoch, systemWide)
        }
        lateinit var sample: Runnable
        sample = Runnable {
            tickStart = System.nanoTime()
            overlapBefore = tracker.overlapLosses
            try {
                val reading = gate.current(System.nanoTime())
                publishedEpoch = reading.epoch
                foreground = reading.packageName
                focused = reading.focusedPackage
                if (!automatic && reading.screenBlocked) {
                    if (!manualBlocked) {
                        tracker.resetLayer(); if(token==generation)recorder.breakTimeline()
                        layer = null; latest = 0L; stale = 0; manualBlocked = true
                    }
                    publishCurrent("paused")
                    return@Runnable
                }
                if (!automatic && manualBlocked) {
                    manualBlocked = false
                    foregroundSince = reading.changedAt
                }
                if (automatic) {
                    foregroundSince = reading.changedAt
                    val eligible = foreground?.takeIf { systemWide || it in autoGames.orEmpty() }
                    if (reading.epoch != lastEpoch || (eligible != null && eligible != selectedPackage)) {
                        tracker.resetLayer(); if(token==generation)recorder.breakTimeline()
                        layer = null
                        latest = 0L
                        stale = 0
                        lastEpoch = reading.epoch
                    }
                    if (eligible == null) {
                        failures = 0
                        publishCurrent(if (selectedPackage == null) "waiting_game" else "paused")
                        return@Runnable
                    }
                    if (selectedPackage != eligible) {
                        if (selectedPackage != null) {
                            archiveSegment(token, gameSwitches)
                            gameSwitches++
                        }
                        selectedPackage = eligible
                        failures = 0
                        tracker = FrameTracker()
                        lastRenderingLayer = null
                        bufferFrames = 0
                        maxReadMs = 0L
                        readCount = 0L
                        totalReadMs = 0.0
                        bufferSpanMs = 0.0
                        schedulingSpanMs = 0.0
                        slowReads = 0L
                        overlapBefore = 0
                        recoveryReads = 0
                        lastLayerRefresh=0L
                    }
                }
                val pkg = selectedPackage ?: return@Runnable
                var prefetched: List<Long>? = null
                if (layer == null || stale >= 4 || tickStart-lastLayerRefresh>=PerformanceCadence.LAYER_REFRESH_NS) {
                    lastLayerRefresh=tickStart
                    val candidates = findLayers(pkg)
                    if (layer == null || layer !in candidates) {
                        var replacement: String? = null
                        var fallback: Pair<String,List<Long>>? = null
                        var discoveryError: Exception? = null
                        for (candidate in candidates) {
                            val values = try { read(candidate) } catch (error: Exception) {
                                if (Thread.currentThread().isInterrupted) throw error
                                if (discoveryError == null) discoveryError = error
                                continue
                            }
                            if (values.isEmpty()) continue
                            val readAt = System.nanoTime()
                            if (!systemWide || values.count { it in foregroundSince..readAt } >= 2) {
                                replacement = candidate; prefetched = values; break
                            }
                            if (fallback == null && values.any { it in foregroundSince..readAt }) fallback = candidate to values
                        }
                        if (replacement == null) fallback?.let { (name, values) ->
                            replacement = name; prefetched = values
                        }
                        if (replacement == null) discoveryError?.let { throw it }
                        if (replacement != layer) {
                            tracker.resetLayer(); if(token==generation)recorder.breakTimeline()
                            latest = 0L
                        }
                        layer = replacement
                    } else if (stale >= 4) {
                        // A recreated surface may coexist with the stale old layer.
                        val old = layer
                        val replacement = candidates.firstOrNull { candidate ->
                            candidate != old &&
                                (!old.orEmpty().contains("SurfaceView", true) || candidate.contains("SurfaceView", true)) &&
                                (try { read(candidate) } catch (error: Exception) {
                                    if (Thread.currentThread().isInterrupted) throw error
                                    emptyList<Long>()
                                }).let { values ->
                                    val readAt = System.nanoTime()
                                    if (systemWide) {
                                        if (values.count { it in foregroundSince..readAt && it > latest } >= 2) { prefetched = values; true } else false
                                    } else if ((values.lastOrNull() ?: 0L) > latest) { prefetched = values; true } else false
                                }
                        }
                        if (replacement != null) {
                            tracker.resetLayer(); if(token==generation)recorder.breakTimeline()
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
                    val times = try{prefetched ?: read(target)}catch(error:Exception){
                        if(Thread.currentThread().isInterrupted||failures!=0)throw error
                        // A failed read does not itself prove a layer change. Retry once
                        // with the existing baseline; accept() still requires real overlap.
                        failures++
                        recoveryReads=SamplingPolicy.RECOVERY_READS
                        publishCurrent("unavailable",error.message?:"Sampling failed")
                        return@Runnable
                    }
                    val latestReading = gate.current(System.nanoTime())
                    foreground = latestReading.packageName
                    focused = latestReading.focusedPackage
                    if (automatic) {
                        if (latestReading.epoch != lastEpoch || latestReading.packageName != pkg) {
                            tracker.resetLayer(); if(token==generation)recorder.breakTimeline()
                            layer = null
                            foreground = latestReading.packageName
                            publishedEpoch = latestReading.epoch
                            publishCurrent("paused")
                            return@Runnable
                        }
                    }
                    if (!automatic && latestReading.screenBlocked) {
                        tracker.resetLayer(); if(token==generation)recorder.breakTimeline()
                        layer = null; latest = 0L; stale = 0; manualBlocked = true
                        publishCurrent("paused")
                        return@Runnable
                    }
                    if (token != generation) return@Runnable
                    // A newly foregrounded app may still expose old frames. Do not bridge its inactive history.
                    val eligibleTimes = when {
                        systemWide -> {
                            val now = System.nanoTime()
                            times.filter { it in foregroundSince..now }
                        }
                        !automatic && foregroundSince > 0L -> times.filter { it >= foregroundSince }
                        else -> times
                    }
                    val recordInterval: ((Long, Long) -> Unit)? = if (recorder.active) { from, to ->
                        if (token == generation) {
                            val actual = gate.current(System.nanoTime())
                            val belongs = when {
                                automatic -> actual.epoch == lastEpoch && actual.packageName == pkg
                                hasForegroundProbe -> actual.packageName == pkg && !actual.screenBlocked && from >= actual.changedAt
                                else -> true
                            }
                            if (belongs) recorder.accept(pkg, from, to)
                        }
                    } else null
                    if (systemWide) tracker.acceptForeground(eligibleTimes, foregroundSince, recordInterval)
                    else tracker.accept(eligibleTimes, recordInterval)
                    if (tracker.fps != null && tracker.fps != 0.0) lastRenderingLayer = target
                    latest = maxOf(latest, eligibleTimes.lastOrNull() ?: 0L)
                    stale = if (eligibleTimes.isEmpty() || tracker.fps == null || tracker.fps == 0.0) stale + 1 else 0
                    val state = when {
                        eligibleTimes.isEmpty() -> "unavailable"
                        tracker.fps == null -> "warming"
                        tracker.fps == 0.0 -> "idle"
                        else -> "monitoring"
                    }
                    publishCurrent(state)
                }
                failures = 0
            } catch (error: Exception) {
                if (!Thread.currentThread().isInterrupted) {
                    failures = (failures + 1).coerceAtMost(3)
                    tracker.resetLayer(); if(token==generation)recorder.breakTimeline()
                    layer = null
                    latest = 0L
                    publishCurrent("unavailable", error.message ?: "Sampling failed")
                    if (systemWide && failures >= 3) nextDelay = maxOf(nextDelay, 750L)
                    if (failures >= 3 && !systemWide) {
                        synchronized(this) {
                            if (token == generation) stopWithState("error")
                        }
                    }
                }
            } finally {
                synchronized(this) {
                    if (token == generation && task != null) {
                        task = executor.schedule(sample, nextDelay, TimeUnit.MILLISECONDS)
                    }
                }
            }
        }
        task = executor.schedule(sample, if (automatic) 0L else initialDelayMs, TimeUnit.MILLISECONDS)
        if (hasForegroundProbe) {
            foregroundTask = foregroundExecutor.scheduleWithFixedDelay({
                val probeStart = System.nanoTime()
                val found = try { windowProbe?.invoke() ?: ForegroundObservation(foregroundProbe?.invoke()) }
                catch (_: Exception) { ForegroundObservation(null) }
                val now = System.nanoTime()
                // Slow probes cannot establish a fresh foreground observation.
                val observation=if (now - probeStart <= 2_000_000_000L) found else ForegroundObservation(null)
                val previous = gate.current(now)
                if (token != generation) return@scheduleWithFixedDelay
                gate.updateObservation(observation, now)
                val changed = gate.current(now).epoch != previous.epoch
                if (changed && automatic) {
                    // Queue on the sampler itself. It cannot interrupt an in-flight read or
                    // create a second sampler; cancel only the scheduled successor.
                    synchronized(this) {
                        if (token == generation && task != null) executor.execute {
                            synchronized(this) {
                                if (token == generation && task != null) {
                                    task?.cancel(false)
                                    task = executor.schedule(sample, 0L, TimeUnit.MILLISECONDS)
                                }
                            }
                        }
                    }
                }
                synchronized(this) {
                    if(token==generation&&recorder.active){
                        val primary=observation.primaryPackage.takeUnless{observation.screenBlocked}
                        recorder.observeForeground(primary?.takeIf{systemWide||if(automatic)it in autoGames.orEmpty() else it==packageName})
                    }
                }
            }, 0, if (systemWide) minOf(foregroundIntervalMs, PerformanceCadence.SYSTEM_FOREGROUND_MS) else foregroundIntervalMs, TimeUnit.MILLISECONDS)
        }
        return snapshot
    }

    fun current(): MonitorSnapshot {
        val value = snapshot
        if (!value.automatic || value.state in setOf("stopped", "error")) return value
        val reading = activeGate?.current(System.nanoTime()) ?: return value
        if (value.state == "waiting_game" && reading.packageName == null && value.packageName == null) return value
        if (reading.epoch == value.foregroundEpoch && reading.packageName == value.foregroundPackage && (value.packageName == reading.packageName || value.packageName == null)) return value
        // A newer foreground observation invalidates the old HUD immediately, even if
        // the SurfaceFlinger command is still in progress. Keep archive data internal.
        return MonitorSnapshot("paused", automatic = true, foregroundPackage = reading.packageName,
            focusedPackage = reading.focusedPackage, gameSwitches = value.gameSwitches,
            elapsedMs = value.elapsedMs, foregroundEpoch = reading.epoch)
    }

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
        recorder.stop(if (state == "stopped") "completed" else "interrupted",if(state=="stopped")"monitor_stopped" else "monitor_error")
        generation++
        foregroundTask?.cancel(true)
        foregroundTask = null
        activeGate = null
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

    @Synchronized private fun publish(token: Long, tracker: FrameTracker, pkg: String?, layer: String?, state: String, error: String? = null, bufferFrames: Int = 0, maxReadMs: Long = 0, automatic: Boolean = false, foreground: String? = null, gameSwitches: Int = 0, lastRenderingLayer: String? = null, readCount: Long = 0, meanReadMs: Double = 0.0, bufferSpanMs: Double = 0.0, nextDelayMs: Long = 0, slowReads: Long = 0, focused: String? = foreground, foregroundEpoch:Long=Long.MIN_VALUE, systemWide:Boolean=false) {
        if (token != generation) return
        snapshot = MonitorSnapshot(
            state, pkg, layer,
            if (state == "monitoring" || (state == "idle" && !systemWide)) tracker.fps else null,
            tracker.average, tracker.minimum, tracker.maximum, tracker.low,
            tracker.frames, tracker.gaps, tracker.graph, error,
            tracker.overlapLosses, tracker.layerChanges, bufferFrames, maxReadMs,
            (System.nanoTime() - startedNs) / 1_000_000, tracker.observedMs, automatic, foreground, gameSwitches, lastRenderingLayer, System.nanoTime(),
            readCount, meanReadMs, bufferSpanMs, nextDelayMs, tracker.idleSamples, slowReads, focused, tracker.low5, foregroundEpoch
        )
    }
}
