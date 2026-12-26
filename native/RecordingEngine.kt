package com.qtools.originos

import java.util.ArrayDeque
import java.util.TreeMap
import java.util.UUID

internal data class RecordingPoint(val ms: Double, val fps: Double, val count: Long, val observedMs: Double, val peakMs: Double = 0.0, val minMs: Double = 0.0, val startMs:Long = 0, val endMs:Long = 0)
internal data class RecordingSnapshot(val id: String, val pkg: String, val apps: List<String>,
    val startedAt: Long, val updatedAt: Long, val elapsedMs: Long, val durationMinutes: Int,
    val active: Boolean, val status: String, val frames: Long, val observedMs: Double,
    val average: Double?, val minimum: Double?, val maximum: Double?, val low: Double?,
    val points: List<RecordingPoint>, val frameTimes: List<Double>, val bucketMs: Long, val startElapsedMs: Long, val statistics: FrameStatistics, val appStats: List<AppFrameSummary>,
    val detailThrough:Int, val sampled:RecordingTimeline.Stats,val detailVersion:Int=1,
    val stopReason:String?=null,val captureDiagnostics:RecordingCaptureDiagnostics=RecordingCaptureDiagnostics())

internal data class RecordingCaptureDiagnostics(val reads:Long=0,val failedReads:Long=0,val totalReadMs:Double=0.0,
    val maxReadMs:Double=0.0,val slowReads:Long=0,val overlapLosses:Long=0,val discontinuities:Long=0)

/** Independent user-initiated recorder. Uses the existing sampler's accepted intervals only. */
internal class RecordingEngine(private val clock: () -> Long = System::nanoTime,
    private val wall: () -> Long = System::currentTimeMillis, private val capacity: Int = 240, private val timerClock: () -> Long = clock,private val fineDetail:Boolean=false) {
    private data class Bucket(var frames:Long,var ns:Double,var peak:Long=0,var min:Long=Long.MAX_VALUE)
    private val distribution=FrameDistribution()
    private var cachedStatsAt=-1L
    private var cachedStats:FrameStatistics?=null
    private val timeline=RecordingTimeline(if(fineDetail)250L else 1000L)
    private val summaryTimeline=if(fineDetail)RecordingTimeline(1000,false)else timeline
    private val appTotals=linkedMapOf<String,Bucket>()
    private val foregroundTotals=linkedMapOf<String,Long>()
    private var foregroundPkg:String?=null
    private var foregroundAt=0L
    private fun eligible(pkg:String?)=pkg!=null&&pkg.isNotBlank()&&pkg !in setOf(
        "android","com.android.systemui","com.qtools"+".originos","com.qtools","com.qtools.workbench",
        "com.bbk.launcher2","com.vivo.launcher","com.android.launcher","com.android.launcher3","com.google.android.apps.nexuslauncher"
    )&&!pkg.endsWith(".launcher")
    private fun foregroundTail(now:Long):Long=(now-foregroundAt).takeIf{it in 0L..2_500_000_000L}?:0L
    @Synchronized fun observeForeground(packageName:String?) {
        if(!active)return
        val now=minOf(timerClock(),deadline())
        val previous=foregroundPkg
        if(previous!=null)foregroundTotals[previous]=(foregroundTotals[previous]?:0L)+foregroundTail(now)
        foregroundPkg=packageName?.takeIf{eligible(it)&&(it in foregroundTotals||foregroundTotals.size<128)}
        foregroundAt=now
        if(foregroundPkg!=null)foregroundTotals.putIfAbsent(foregroundPkg!!,0L)
    }
    private fun primaryPackage(now:Long):String{
        val candidate=foregroundTotals.maxByOrNull{(name,time)->time+if(name==foregroundPkg)foregroundTail(now)else 0L}
        if(candidate!=null&&(candidate.value>0||candidate.key==foregroundPkg))return candidate.key
        return appTotals.filterKeys{eligible(it)&&it!="Other applications"}.maxByOrNull{it.value.ns}?.key
            ?:pkg.takeIf{eligible(it)}?:"android"
    }
    private var id = ""
    private var pkg = ""
    private val apps = linkedSetOf<String>()
    private var start = 0L
    private var startWall = 0L
    private var startTimer = 0L
    // The two clock reads are not simultaneous. Keep a stable mapping within a run;
    // only a substantial elapsed-realtime advance (e.g. suspend) changes the offset.
    private var elapsedOffset = 0L
    private var end = 0L
    private var minutes = 0
    @Volatile var active = false
        private set
    private var status = "completed"
    private var stopReason:String?=null
    private var capture=RecordingCaptureDiagnostics()
    private var last = 0L
    private var frames = 0L
    private var total = 0.0
    private var minimum: Double? = null
    private var maximum: Double? = null
    private val recent = ArrayDeque<Long>()
    private val bins = TreeMap<Long, Bucket>()
    private var widthNs = 1_000_000_000L
    init { require(capacity >= 2) }

    @Synchronized fun clear() { cachedStatsAt=-1L;cachedStats=null;active = false; id = ""; recent.clear(); bins.clear(); distribution.clear(); timeline.clear();if(fineDetail)summaryTimeline.clear(); appTotals.clear(); apps.clear(); foregroundTotals.clear(); foregroundPkg=null; foregroundAt=0 }

    @Synchronized fun start(packageName: String?, duration: Int): RecordingSnapshot {
        require(duration in setOf(0,5,10,15,20))
        check(!active) { "Recording already active" }
        id = UUID.randomUUID().toString()
        pkg = packageName.orEmpty()
        apps.clear()
        start = clock(); startTimer = timerClock(); elapsedOffset = 0L; startWall = wall(); end = startTimer; minutes = duration
        last = start; frames = 0; total = 0.0; minimum = null; maximum = null
        recent.clear(); bins.clear(); distribution.clear(); cachedStatsAt=-1L;cachedStats=null;timeline.clear();if(fineDetail)summaryTimeline.clear(); appTotals.clear(); foregroundTotals.clear(); foregroundPkg=null; foregroundAt=startTimer; widthNs = 1_000_000_000L
        status = "recording"; stopReason=null;capture=RecordingCaptureDiagnostics();active = true
        return snapshot()!!
    }

    private fun deadline(): Long = if (minutes == 0) Long.MAX_VALUE else startTimer + minutes * 60_000_000_000L
    private fun expire(now: Long) {
        if (active && now >= deadline()) { end = deadline(); active = false; status = "completed";stopReason="timer_expired"; timeline.finish((end-startTimer)/1_000_000);if(fineDetail)summaryTimeline.finish((end-startTimer)/1_000_000) }
    }

    @Synchronized fun accept(packageName: String, from: Long, to: Long) {
        // Ignore pre-start, overlapping, unknown-gap and post-deadline intervals.
        if (!active) return
        val now = clock()
        val timerNow = timerClock()
        val afterClock = clock()
        val frameAt = timerNow - (now - to)
        if (from >= start && from >= last && to > from && frameAt <= deadline() && to <= now) {
            if (pkg.isBlank()) pkg = packageName
            apps.add(packageName)
            last = to
            val delta = to - from
            frames++; total += delta
            distribution.add(delta)
            val measuredOffset=(timerNow-startTimer)-(afterClock-start)
            if(measuredOffset-elapsedOffset>20_000_000L){
                elapsedOffset=measuredOffset
                timeline.discontinuity();if(fineDetail)summaryTimeline.discontinuity()
            }
            val relativeEnd=to-start+elapsedOffset
            // Keep elapsed-time placement stable across normal read latency.
            timeline.add(packageName,relativeEnd-delta,relativeEnd)
            if(fineDetail)summaryTimeline.add(packageName,relativeEnd-delta,relativeEnd)
            val key=if(packageName in appTotals||appTotals.size<127)packageName else "Other applications"
            val app=appTotals.getOrPut(key){Bucket(0,0.0)}
            app.frames++;app.ns+=delta
            val fps = 1e9 / delta
            minimum = minimum?.let { minOf(it, fps) } ?: fps
            maximum = maximum?.let { maxOf(it, fps) } ?: fps
            if(recent.size==120)recent.removeFirst()
            recent.addLast(delta)
            coarsen(relativeEnd.coerceAtLeast(0))
            val index = (relativeEnd - 1).coerceAtLeast(0) / widthNs
            val old=bins.getOrPut(index){Bucket(0,0.0)}
            old.frames++;old.ns+=delta;old.peak=maxOf(old.peak,delta);old.min=minOf(old.min,delta)
        }
    }

    // Include idle tails in the resolution limit; retain every populated bucket.
    private fun coarsen(elapsedNs: Long) {
        while (elapsedNs / widthNs >= capacity) {
            val merged = TreeMap<Long, Bucket>()
            for ((key, value) in bins) {
                val index = key / 2
                val old = merged[index] ?: Bucket(0,0.0)
                merged[index] = Bucket(old.frames + value.frames, old.ns + value.ns,maxOf(old.peak,value.peak),minOf(old.min,value.min))
            }
            bins.clear(); bins.putAll(merged); widthNs *= 2
        }
    }

    @Synchronized fun stop(reason: String = "completed",cause:String=if(reason=="completed")"manual_stop" else "interrupted"): RecordingSnapshot? {
        expire(timerClock())
        if (active) {
            end = minOf(timerClock(), deadline()); active = false; status = reason;stopReason=cause; timeline.finish((end-startTimer)/1_000_000);if(fineDetail)summaryTimeline.finish((end-startTimer)/1_000_000)
        }
        return snapshot()
    }

    @Synchronized fun noteRead(costMs:Double,success:Boolean,bufferSpanMs:Double){
        if(!active)return
        capture=capture.copy(reads=capture.reads+1,failedReads=capture.failedReads+if(success)0 else 1,
            totalReadMs=capture.totalReadMs+costMs,maxReadMs=maxOf(capture.maxReadMs,costMs),
            slowReads=capture.slowReads+if(bufferSpanMs>0&&costMs>=bufferSpanMs)1 else 0)
    }
    @Synchronized fun noteOverlapLoss(count:Int){if(active&&count>0)capture=capture.copy(overlapLosses=capture.overlapLosses+count)}
    @Synchronized fun breakTimeline() { if(active){capture=capture.copy(discontinuities=capture.discontinuities+1);timeline.discontinuity();if(fineDetail)summaryTimeline.discontinuity()} }
    @Synchronized fun detail(recordId:String,from:Int,until:Int):List<RecordingTimeline.Point> {
        check(id.isNotEmpty()&&id==recordId){"Recording changed"}
        return timeline.page(from,until)
    }

    @Synchronized fun acknowledgeDetail(recordId:String,until:Int){
        check(id.isNotEmpty()&&id==recordId){"Recording changed"}
        timeline.acknowledge(until)
    }
    @Synchronized fun snapshot(): RecordingSnapshot? {
        if (id.isEmpty()) return null
        val now = timerClock()
        expire(now)
        val elapsed = ((if (active) now else end) - startTimer).coerceAtLeast(0) / 1_000_000
        coarsen(elapsed * 1_000_000)
        val stats=cachedStats?.takeIf{cachedStatsAt==frames}?:distribution.snapshot().also{cachedStats=it;cachedStatsAt=frames}
        val graph = ArrayList<Double>(120)
        val iterator = recent.descendingIterator()
        while (iterator.hasNext() && graph.size < 120) graph.add(iterator.next()/1e6)
        graph.reverse()
        return RecordingSnapshot(id, primaryPackage(if(active)now else end), apps.toList(), startWall, startWall + elapsed,
            elapsed, minutes, active, status, frames, total / 1e6,
            if (frames > 0) frames * 1e9 / total else null, minimum, maximum, stats.low1,
            bins.map { (key,value) -> RecordingPoint(minOf(elapsed.toDouble(), (key + .5) * widthNs / 1e6),
                value.frames * 1e9 / value.ns, value.frames, value.ns / 1e6,value.peak/1e6,value.min/1e6,key*widthNs/1_000_000,minOf(elapsed,(key+1)*widthNs/1_000_000)) },
            graph, widthNs / 1_000_000,startTimer/1_000_000,stats,appTotals.map { (name,v)->AppFrameSummary(name,v.frames,v.ns/1e6,v.frames*1e9/v.ns) },timeline.through(),summaryTimeline.stats(),if(fineDetail)2 else 1,stopReason,capture)
    }
}
