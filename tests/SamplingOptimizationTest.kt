package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.ceil
import kotlin.random.Random

class SamplingOptimizationTest {
    @Test fun presentationParserMatchesLegacy(){
        val random=Random(71)
        repeat(100){
            val raw=buildString{
                appendLine("8333333")
                repeat(128){
                    val n=random.nextLong(-2,200)
                    appendLine(if(it%7==0)"0 "+Long.MAX_VALUE+" 0" else if(it%11==0)"bad" else "  0\t"+n+"  0 ")
                }
            }
            val expected=raw.lineSequence().drop(1).mapNotNull{line->
                val columns=line.trim().split(Regex("\\s+"))
                if(columns.size==3)columns[1].toLongOrNull()else null
            }.filter{it>0&&it!=Long.MAX_VALUE}.distinct().sorted().toList()
            assertEquals(expected,PresentationParser.parse(raw))
        }
        assertEquals(listOf(10L,20L),PresentationParser.parse("1\n0 10 0\n0 10 0\n0 20 0"))
    }
    @Test fun policyReservesHistoryAndBacksOffOutsideGames() {
        assertEquals(380L, SamplingPolicy.delayMs("monitoring", 1033.3, 20, false))
        assertEquals(173L, SamplingPolicy.delayMs("monitoring", 430.5, 20, false))
        assertEquals(50L, SamplingPolicy.delayMs("monitoring", 430.5, 1700, false))
        assertEquals(100L, SamplingPolicy.delayMs("monitoring", 430.5, 20, true))
        assertEquals(400L, SamplingPolicy.delayMs("paused", 430.5, 20, false))
        assertEquals(350L, SamplingPolicy.delayMs("searching", 0.0, 0, false))
    }

    @Test fun recoveryIsBoundedAndResetsAfterStableReads(){
        var remaining=SamplingPolicy.recoveryRemaining(0,true)
        assertEquals(3,remaining)
        repeat(2){remaining=SamplingPolicy.recoveryRemaining(remaining,false);assertTrue(remaining>0)}
        assertEquals(0,SamplingPolicy.recoveryRemaining(remaining,false))
        assertEquals(3,SamplingPolicy.recoveryRemaining(remaining,true))
        assertEquals(0,SamplingPolicy.recoveryRemaining(0,false))
        assertEquals(100L,SamplingPolicy.delayMs("unavailable",400.0,10,true))
        assertEquals(350L,SamplingPolicy.delayMs("unavailable",400.0,10,false))
    }

    @Test fun transientReadFailureRecoversExistingOverlapWithoutInventingFrames(){
        val calls=java.util.concurrent.atomic.AtomicInteger()
        val monitor=LiveMonitor({listOf("SurfaceView-test")},{
            val n=calls.getAndIncrement()
            if(n==1)throw IllegalStateException("temporary read failure")
            (n*10..n*10+60).map{1_000_000_000L+it*16_666_667L}
        },initialDelayMs=0,intervalMs=200)
        try{
            monitor.start("game.example")
            val deadline=System.nanoTime()+5_000_000_000L
            var result=monitor.current()
            while(result.frames<20&&System.nanoTime()<deadline){
                Thread.sleep(5);result=monitor.current()
            }
            assertTrue("Expected recovered frames: "+result,result.frames>=20)
            assertEquals(0,result.gaps);assertEquals(0,result.overlapLosses)
            assertEquals(0,result.layerChanges)
            assertEquals(60.0,result.average!!,0.001)
        }finally{monitor.close()}
    }

    @Test fun rollingPercentileMatchesSortingReferenceThroughEviction() {
        val tracker = FrameTracker()
        val random = Random(42)
        val history = ArrayList<Long>()
        var now = 1_000_000_000L
        tracker.accept(listOf(now))
        repeat(500) {
            val batch = mutableListOf(now)
            repeat(30) {
                val delta = if (random.nextInt(100) == 0) 100_000_000L else 6_900_000L + random.nextInt(100_000)
                history.add(delta)
                now += delta
                batch.add(now)
            }
            tracker.accept(batch)
            val recent = history.takeLast(6000)
            if (recent.size >= 100) {
                val count = ceil(recent.size * .01).toInt()
                val expected = 1e9 / recent.sortedDescending().take(count).average()
                assertEquals(expected, tracker.low!!, 1e-9)
            }
            assertEquals(recent.takeLast(120).map { it / 1e6 }, tracker.graph)
        }
        assertEquals(15000L, tracker.frames)
        val min = tracker.minimum
        tracker.accept(listOf(now))
        assertEquals(0.0, tracker.fps!!, 0.0)
        assertEquals(1L, tracker.idleSamples)
        assertEquals(min, tracker.minimum)
    }

    @Test fun adaptiveSchedulerDoesNotDuplicateCandidateReadsOrRunAfterStop() {
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val focus = java.util.concurrent.atomic.AtomicReference<String?>("game.example")
        val monitor = LiveMonitor({ listOf("SurfaceView-test") }, {
            val n = calls.getAndIncrement()
            (n*20..n*20+62).map { 1_000_000_000L + it * 6_944_444L }
        }, 0, 200, { focus.get() }, 20)
        fun await(predicate: (MonitorSnapshot) -> Boolean): MonitorSnapshot {
            val end = System.nanoTime() + 5_000_000_000L
            while (System.nanoTime() < end) {
                val snapshot = monitor.current()
                if (predicate(snapshot)) return snapshot
                Thread.sleep(5)
            }
            error("Timed out: " + monitor.current())
        }
        try {
            monitor.startAuto(setOf("game.example"))
            val live = await { it.state == "monitoring" && it.frames >= 40 }
            assertEquals(live.frames / 20 + 1, live.readCount)
            assertTrue(live.nextDelayMs in 50..193)
            assertEquals(144.0, live.average!!, 0.001)
            focus.set("launcher.app")
            val paused = await { it.state == "paused" }
            assertEquals(400L, paused.nextDelayMs)
            val count = calls.get()
            Thread.sleep(850)
            assertEquals(count, calls.get())
            focus.set("game.example")
            await { it.state == "monitoring" && it.frames > paused.frames }
            val stopped = monitor.stop()
            Thread.sleep(450)
            assertEquals(stopped, monitor.current())
        } finally { monitor.close() }
    }

    @Test fun timeStatsDoesNotCombineOrLeakOtherLayerRecords() {
        val dump = """
            layerName = SurfaceView[game.example/.Main](BLAST)#11
            packageName =
            uid = 101
            totalFrames = 200
            averageFPS = 120.3
            presentToPresent histogram:
            8ms=190 9ms=10
            postToPresent histogram:
            4ms=200
            layerName = SurfaceView[game.example.other/.Main](BLAST)#12
            totalFrames = 9999
            averageFPS = 60
        """.trimIndent()
        val report = TimeStatsDiagnostic.report(dump, "game.example")
        assertTrue(report.contains("120.3"))
        assertTrue(report.contains("8ms=190"))
        assertFalse(report.contains("4ms=200"))
        assertFalse(report.contains("9999"))
        assertFalse(report.contains("game.example.other"))
        assertTrue(TimeStatsDiagnostic.report(dump, "missing.game").contains("No matching"))
    }

    @Test fun commandDeadlineAndBoundedOutput() {
        DumpRunner(deadlineMs = 200, maxChars = 16).use { runner ->
            assertEquals("ok", runner.run(listOf("sh", "-c", "printf ok")))
            assertTrue(runCatching { runner.run(listOf("sh", "-c", "printf 12345678901234567890")) }.isFailure)
            val before = System.nanoTime()
            val error = runCatching { runner.run(listOf("sh", "-c", "exec sleep 3")) }.exceptionOrNull()
            assertTrue(error?.message?.contains("timed out") == true)
            assertTrue((System.nanoTime() - before) / 1e9 < 2.5)
            assertEquals("ok", runner.run(listOf("sh", "-c", "printf ok")))
        }
    }
}
