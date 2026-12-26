package com.qtools.originos

import java.util.Locale
import org.json.JSONObject
import org.json.JSONArray

class QToolsService : IQToolsService.Stub() {
    private val runner = DumpRunner()
    private val foregroundRunner=DumpRunner(PerformanceCadence.FOREGROUND_DUMP_MS,262144)
    private val surfaceBinder=PerformanceBinderDump("SurfaceFlinger")
    private val activityBinder=PerformanceBinderDump("activity")
    private val cliReads=java.util.concurrent.atomic.AtomicLong()
    private fun transportStats()=JSONObject().put("binderSurfaceReads",surfaceBinder.successes.get())
        .put("binderForegroundReads",activityBinder.successes.get()).put("binderFailures",surfaceBinder.failures.get()+activityBinder.failures.get())
        .put("cliReads",cliReads.get())
    private data class TransportBaseline(val id:String,val surface:Long,val foreground:Long,val failures:Long,val cli:Long,val cpuMs:Long)
    private val transportLock=Any()
    private var recordingBaseline:TransportBaseline?=null
    private var finalTransport:Pair<String,JSONObject>?=null
    private fun transportBaseline(id:String)=TransportBaseline(id,surfaceBinder.successes.get(),activityBinder.successes.get(),
        surfaceBinder.failures.get()+activityBinder.failures.get(),cliReads.get(),android.os.Process.getElapsedCpuTime())
    private fun recordingTransport(s:RecordingSnapshot):JSONObject=synchronized(transportLock){
        finalTransport?.takeIf{it.first==s.id}?.let{return@synchronized it.second}
        val base=recordingBaseline?.takeIf{it.id==s.id}?:return@synchronized JSONObject().put("scope","unavailable")
        val now=transportBaseline(s.id)
        val out=JSONObject().put("scope","recording").put("binderSurfaceReads",(now.surface-base.surface).coerceAtLeast(0))
            .put("binderForegroundReads",(now.foreground-base.foreground).coerceAtLeast(0)).put("binderFailures",(now.failures-base.failures).coerceAtLeast(0))
            .put("cliReads",(now.cli-base.cli).coerceAtLeast(0)).put("providerProcessCpuMs",(now.cpuMs-base.cpuMs).coerceAtLeast(0))
        if(!s.active)finalTransport=s.id to out
        out
    }
    @Volatile private var cpuStartMs = 0L
    @Volatile private var cpuEndMs: Long? = null
    private val monitor = LiveMonitor(::findLayers, ::presentationTimes, windowProbe = ::foregroundObservation, foregroundIntervalMs = PerformanceCadence.FOREGROUND_MS, recordingClock = android.os.SystemClock::elapsedRealtimeNanos)
    override fun startMonitoring(packageName: String): String {
        require(PACKAGE_NAME.matches(packageName)) { "Enter a valid game package name." }
        val started = monitor.start(packageName)
        cpuStartMs = android.os.Process.getElapsedCpuTime()
        cpuEndMs = null
        return started.asJson()
    }
    override fun startAutoMonitoring(gamePackages: Array<String>): String {
        require(gamePackages.all { PACKAGE_NAME.matches(it) }) { "Invalid game package." }
        val started = monitor.startAuto(gamePackages.toSet())
        cpuStartMs = android.os.Process.getElapsedCpuTime()
        cpuEndMs = null
        return started.asJson()
    }

    override fun startSystemMonitoring(): String {
        val started = monitor.startSystem()
        cpuStartMs = android.os.Process.getElapsedCpuTime()
        cpuEndMs = null
        return started.asJson()
    }

    private fun foregroundObservation(): ForegroundObservation {
        val start=android.os.SystemClock.elapsedRealtime()
        val raw=activityBinder.read(arrayOf("activities"),PerformanceDumpPolicy::foreground)
            ?:run{
                if(Thread.currentThread().isInterrupted)throw InterruptedException()
                // A slow failed direct probe must not be followed by another long
                // probe in the same freshness window. Retry CLI next scheduled cycle.
                if(android.os.SystemClock.elapsedRealtime()-start>PerformanceCadence.FOREGROUND_FALLBACK_BUDGET_MS)return ForegroundObservation(null)
                cliReads.incrementAndGet()
                foregroundRunner.select(listOf("/system/bin/dumpsys","-t","1","activity","activities"), ForegroundParser::retainedLine)
            }
        return if (PerformanceDumpPolicy.foreground(raw)) ForegroundParser.observation(raw) else ForegroundObservation(null)
    }

    override fun recordingStart(minutes: Int): String = synchronized(transportLock){
        val baseline=transportBaseline("")
        val started=monitor.recordingStart(minutes)
        recordingBaseline=baseline.copy(id=started.id);finalTransport=null
        started.asJson().toString()
    }
    override fun recordingStop(): String = monitor.recordingStop()?.asJson()?.toString() ?: "null"
    override fun recordingDetail(id:String,from:Int,until:Int):String {
        val points=monitor.recordingDetail(id,from,until)
        return JSONObject().put("id",id).put("from",from).put("until",until)
            .put("points",JSONArray(points.map { p->JSONArray(listOf(p.index,p.frames,p.observedMs,p.minMs,p.peakMs,p.firstMs,p.lastMs,p.coverageMs,p.segment,p.valid,p.packageName?:JSONObject.NULL)) })).toString()
    }
    override fun acknowledgeRecordingDetail(id:String,until:Int){monitor.acknowledgeRecordingDetail(id,until)}
    override fun monitorSnapshot(): String = monitor.current().asJson()
    override fun stopMonitoring(): String {
        val stopped = monitor.stop()
        if (cpuEndMs == null) cpuEndMs = android.os.Process.getElapsedCpuTime()
        return stopped.asJson()
    }
    override fun completedSegments(after: Int, before: Int): String = JSONArray(monitor.completedSince(after, before).map { JSONObject(it.asJson()) }).toString()

    override fun layers(): String = surfaceFlinger("--list")
    override fun timeStats(packageName: String): String {
        require(PACKAGE_NAME.matches(packageName)) { "Enter a valid game package name." }
        require(monitor.current().state in setOf("stopped", "error")) { "Stop monitoring before TimeStats diagnostics." }
        return TimeStatsDiagnostic.report(surfaceFlinger("--timestats", "-dump"), packageName)
    }

    override fun captureFrameTimes(packageName: String): String {
        require(PACKAGE_NAME.matches(packageName)) { "Enter a valid game package name." }
        Thread.sleep(8_000)

        val candidates = findLayers(packageName)
        check(candidates.isNotEmpty()) {
            "No rendering surface found for $packageName. Open the game and keep it on screen during capture."
        }

        val baselines = candidates.mapNotNull { candidate ->
            presentationTimes(candidate).lastOrNull()?.let { candidate to it }
        }
        Thread.sleep(500)

        for ((candidate, latestBeforeCapture) in baselines) {
            val times = presentationTimes(candidate).filter { it > latestBeforeCapture }
            if (times.size < 2) continue

            val fps = (times.size - 1) * 1_000_000_000.0 / (times.last() - times.first())
            return buildString {
                appendLine("Estimated FPS: " + String.format(Locale.US, "%.2f", fps))
                appendLine("Presented frames: " + times.size)
                appendLine("Layer: $candidate")
                appendLine()
                appendLine("Presentation timestamps (ns)")
                append(times.joinToString("\n"))
            }
        }

        error("No new presentation timestamps for $packageName. Keep the game actively rendering during capture.")
    }

    private fun findLayers(packageName: String): List<String> =
        RenderingLayers.candidates(layers(), packageName)

    private fun presentationTimes(layer: String): List<Long> =
        PresentationParser.parse(surfaceFlinger("--latency",layer))

    private fun surfaceFlinger(vararg args: String): String {
        val direct=if(args.firstOrNull() in setOf("--list","--latency"))surfaceBinder.read(args){raw->
            if(args[0]=="--latency")PerformanceDumpPolicy.latency(raw)
            else PerformanceDumpPolicy.layerList(raw)
        }else null
        if(direct!=null)return direct
        if(Thread.currentThread().isInterrupted)throw InterruptedException()
        cliReads.incrementAndGet()
        return runner.run(listOf("/system/bin/dumpsys", "-t", "3", "SurfaceFlinger") + args)
    }

    internal fun closeForDaemon(){monitor.close();surfaceBinder.close();activityBinder.close();foregroundRunner.close();runner.close()}
    override fun destroy() {
        closeForDaemon()
        kotlin.system.exitProcess(0)
    }

    private fun MonitorSnapshot.asJson(): String = JSONObject()
        .put("recording", monitor.recordingSnapshot()?.asJson() ?: JSONObject.NULL)
        .put("state", state)
        .put("packageName", packageName ?: JSONObject.NULL)
        .put("layer", layer ?: JSONObject.NULL)
        .put("fps", fps ?: JSONObject.NULL)
        .put("average", average ?: JSONObject.NULL)
        .put("minimum", minimum ?: JSONObject.NULL)
        .put("maximum", maximum ?: JSONObject.NULL)
        .put("low", low ?: JSONObject.NULL)
        .put("low5",low5?:JSONObject.NULL)
        .put("frames", frames)
        .put("gaps", gaps)
        .put("overlapLosses", overlapLosses)
        .put("layerChanges", layerChanges)
        .put("bufferFrames", bufferFrames)
        .put("maxReadMs", maxReadMs)
        .put("elapsedMs", elapsedMs)
        .put("observedMs", observedMs)
        .put("automatic", automatic)
        .put("foregroundPackage", foregroundPackage ?: JSONObject.NULL)
        .put("focusedPackage", focusedPackage ?: JSONObject.NULL)
        .put("gameSwitches", gameSwitches)
        .put("lastRenderingLayer", lastRenderingLayer ?: JSONObject.NULL)
        .put("sampledAtNs", sampledAtNs)
        .put("readCount", readCount)
        .put("transportDiagnostics",transportStats())
        .put("meanReadMs", meanReadMs)
        .put("bufferSpanMs", bufferSpanMs)
        .put("nextDelayMs", nextDelayMs)
        .put("idleSamples", idleSamples)
        .put("slowReads", slowReads)
        .put("serviceCpuMs", if (cpuStartMs == 0L) JSONObject.NULL else
            ((cpuEndMs ?: android.os.Process.getElapsedCpuTime()) - cpuStartMs).coerceAtLeast(0))
        .put("frameTimes", JSONArray(frameTimes))
        .put("error", error ?: JSONObject.NULL)
        .toString()

    private fun RecordingSnapshot.asJson(): JSONObject = JSONObject()
        .put("id",id).put("packageName",pkg).put("apps",JSONArray(apps))
        .put("startedAt",startedAt).put("updatedAt",updatedAt).put("recordingElapsedMs",elapsedMs)
        .put("durationMinutes",durationMinutes).put("active",active).put("historyStatus",status)
        .put("frames",frames).put("observedMs",observedMs).put("average",average ?: JSONObject.NULL)
        .put("minimum",minimum ?: JSONObject.NULL).put("maximum",maximum ?: JSONObject.NULL)
        .put("low",statistics.low1 ?: JSONObject.NULL).put("minimumKind","interval")
        .put("startElapsedMs",startElapsedMs)
        .put("stopReason",stopReason?:JSONObject.NULL)
        .put("transportDiagnostics",recordingTransport(this))
        .put("captureDiagnostics",JSONObject().put("reads",captureDiagnostics.reads).put("failedReads",captureDiagnostics.failedReads)
            .put("meanReadMs",if(captureDiagnostics.reads>0)captureDiagnostics.totalReadMs/captureDiagnostics.reads else 0.0)
            .put("maxReadMs",captureDiagnostics.maxReadMs).put("slowReads",captureDiagnostics.slowReads)
            .put("overlapLosses",captureDiagnostics.overlapLosses).put("discontinuities",captureDiagnostics.discontinuities))
        .put("detailVersion",detailVersion).put("detailThrough",detailThrough).put("detailLimitMs",7_200_000L)
        .put("sampleStatistics",JSONObject().put("count",sampled.count).put("minimum",sampled.min?:JSONObject.NULL)
            .put("maximum",sampled.max?:JSONObject.NULL).put("jitter",sampled.jitter?:JSONObject.NULL))
        .put("frameStatistics",JSONObject().put("low5",statistics.low5?:JSONObject.NULL).put("low1",statistics.low1?:JSONObject.NULL)
            .put("low01",statistics.low01?:JSONObject.NULL).put("p50",statistics.p50?:JSONObject.NULL).put("p95",statistics.p95?:JSONObject.NULL)
            .put("p99",statistics.p99?:JSONObject.NULL).put("p999",statistics.p999?:JSONObject.NULL).put("jitter",statistics.jitter?:JSONObject.NULL)
            .put("over33",statistics.over33).put("over50",statistics.over50).put("over100",statistics.over100).put("ranges",JSONArray(statistics.ranges)).put("rangeMs",JSONArray(statistics.rangeMs)))
        .put("appStats",JSONArray(appStats.map { JSONObject().put("packageName",it.pkg).put("frames",it.frames).put("observedMs",it.observedMs).put("average",it.average) }))
        .put("frameTimes",JSONArray(frameTimes)).put("bucketMs",bucketMs)
        .put("points",JSONArray(points.map { JSONObject().put("ms",it.ms).put("fps",it.fps)
            .put("count",it.count).put("observedMs",it.observedMs).put("peakMs",it.peakMs).put("minMs",it.minMs).put("startMs",it.startMs).put("endMs",it.endMs) }))

    private companion object {
        val PACKAGE_NAME = Regex("[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)+")
        val WHITESPACE = Regex("\\s+")
    }
}
