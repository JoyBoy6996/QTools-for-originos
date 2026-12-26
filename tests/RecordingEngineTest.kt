package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class RecordingEngineTest {
    @Test fun diagnosticsAreSessionScopedAndFreezeAtStop(){
        var now=1_000_000_000L
        val r=RecordingEngine({now},{0L})
        r.noteRead(99.0,true,100.0)
        r.start("game.example",0)
        r.noteRead(12.0,true,10.0)
        r.noteRead(8.0,false,0.0)
        r.noteOverlapLoss(2)
        now+=20_000_000
        val finished=r.stop()!!
        assertEquals("manual_stop",finished.stopReason)
        assertEquals(2L,finished.captureDiagnostics.reads)
        assertEquals(1L,finished.captureDiagnostics.failedReads)
        assertEquals(1L,finished.captureDiagnostics.slowReads)
        assertEquals(2L,finished.captureDiagnostics.overlapLosses)
        r.noteRead(50.0,true,10.0)
        assertEquals(finished,r.snapshot())
        assertEquals(0L,r.start("game.example",0).captureDiagnostics.reads)
    }
    @Test fun noRecordingUntilRequestedAndAcrossAppsWithoutReplay() {
        var now = 1_000_000_000L
        val recorder = RecordingEngine({now},{12345L})
        recorder.accept("game.first",now,now+1)
        assertNull(recorder.snapshot())
        val started = recorder.start("game.first",0)
        val origin = now
        now += 100_000_000
        recorder.accept("game.first",origin-1,origin+1)
        recorder.accept("game.first",origin,origin+10_000_000)
        recorder.accept("game.first",origin,origin+10_000_000)
        recorder.accept("app.second",origin+20_000_000,origin+40_000_000)
        val record = recorder.stop()!!
        assertEquals(started.id,record.id)
        assertEquals(2L,record.frames)
        assertEquals(30.0,record.observedMs,0.001)
        assertEquals(66.6666667,record.average!!,0.001)
        assertEquals(listOf("game.first","app.second"),record.apps)
        assertEquals(100L,record.elapsedMs)
        assertFalse(record.active)
        recorder.accept("app.second",origin+40_000_000,origin+50_000_000)
        assertEquals(record,recorder.snapshot())
        recorder.clear()
        assertNull(recorder.snapshot())
    }

    @Test fun titleUsesForegroundDurationNotInitialAppOrFrameCount(){
        var now=1_000_000_000L
        val recorder=RecordingEngine({now},{1000L})
        recorder.start("android",0)
        recorder.observeForeground("com.qtools.originos")
        repeat(10){now+=1_000_000_000L;recorder.observeForeground("com.qtools.originos")}
        recorder.observeForeground("game.first")
        repeat(5){now+=1_000_000_000L;recorder.observeForeground("game.first")}
        recorder.observeForeground("game.second")
        repeat(60){now+=1_000_000_000L;recorder.observeForeground("game.second")}
        recorder.observeForeground("com.bbk.launcher2")
        repeat(90){now+=1_000_000_000L;recorder.observeForeground("com.bbk.launcher2")}
        assertEquals("game.second",recorder.stop()!!.pkg)
        assertEquals(0L,recorder.snapshot()!!.frames)
    }

    @Test fun timedRecordingUsesElapsedClockIncludingSuspend() {
        var now = 1_000_000_000L
        var elapsed = 5_000_000_000L
        val recorder = RecordingEngine({now},{1000L},timerClock={elapsed})
        recorder.start("game.first",5)
        val start = now
        now += 20_000_000; elapsed += 20_000_000
        recorder.accept("game.first",start,now)
        elapsed += 300_000_000_000L
        val finished = recorder.snapshot()!!
        assertFalse(finished.active)
        assertEquals(300_000L,finished.elapsedMs)
        assertEquals("completed",finished.status)
        assertEquals("timer_expired",finished.stopReason)
        assertEquals(1L,finished.frames)
        assertEquals(finished,recorder.stop("interrupted"))
    }

    @Test fun longIdleTailCoarsensTimelineWithoutInventingFrames() {
        var now = 1_000_000_000L
        val recorder = RecordingEngine({now},{1000L},capacity=8)
        recorder.start("game.first",0)
        val from = now
        now += 10_000_000
        recorder.accept("game.first",from,now)
        now += 1_500_000_000_000L
        val record = recorder.stop()!!
        assertEquals(1L,record.frames)
        assertEquals(1L,record.points.sumOf { it.count })
        assertTrue(record.elapsedMs / record.bucketMs < 8)
        assertEquals(10.0,record.observedMs,0.001)
    }

    @Test fun coarseningPreservesBeginningCountsAndDuration() {
        var now = 1_000_000_000L
        val recorder = RecordingEngine({now},{1000L},capacity=8)
        recorder.start("game.first",0)
        repeat(1500) {
            val from = now
            now += 10_000_000
            recorder.accept("game.first",from,now)
            now += 990_000_000
        }
        val record = recorder.stop()!!
        assertEquals(1500_000L,record.elapsedMs)
        assertEquals(1500L,record.frames)
        assertTrue(record.points.size<=8)
        assertEquals(1500L,record.points.sumOf { it.count })
        assertEquals(15000.0,record.points.sumOf { it.observedMs },0.001)
        assertEquals(100.0,record.low!!,0.001)
        assertTrue(record.points.first().ms < 300_000)
        assertTrue(record.points.last().ms > 1_200_000)
    }

    @Test fun systemWideMonitorDoesNotAutoRecordAndSwitchKeepsOneRecording() {
        val focus = AtomicReference<String?>("launcher.app")
        val reads = AtomicInteger()
        val monitor = LiveMonitor({ listOf("SurfaceView-"+it) }, {
            reads.incrementAndGet()
            val now = System.nanoTime()
            (0..12).map { now - (12-it)*10_000_000L }
        },0,20,{focus.get()},10)
        fun await(predicate:()->Boolean) {
            val end=System.nanoTime()+4_000_000_000L
            while(System.nanoTime()<end) {
                if(predicate()) return
                Thread.sleep(10)
            }
            error("Timed out: "+monitor.current())
        }
        try {
            monitor.startSystem()
            await { monitor.current().state=="monitoring" && monitor.current().packageName=="launcher.app" }
            assertNull(monitor.recordingSnapshot())
            val started=monitor.recordingStart(0)
            await { (monitor.recordingSnapshot()?.frames ?:0L)>0 }
            focus.set("game.example")
            await { monitor.recordingSnapshot()?.apps?.contains("game.example")==true }
            val finished=monitor.recordingStop()!!
            assertEquals(started.id,finished.id)
            assertTrue(finished.apps.contains("launcher.app"))
            assertTrue(finished.apps.contains("game.example"))
            assertTrue(monitor.current().state!="stopped")
            monitor.stop()
            assertEquals(finished,monitor.recordingSnapshot())
        } finally {monitor.close()}
    }
}
