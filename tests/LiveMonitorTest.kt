package com.qtools.originos

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import org.junit.Assert.*

class LiveMonitorTest {
    private fun await(m: LiveMonitor, predicate: (MonitorSnapshot) -> Boolean): MonitorSnapshot {
        val deadline = System.nanoTime() + 3_000_000_000L
        while (System.nanoTime() < deadline) {
            val s = m.current()
            if (predicate(s)) return s
            Thread.sleep(5)
        }
        error("Timed out: " + m.current())
    }

    @Test fun samplingLayerReplacementStopRestart() {
        val oldCount = AtomicInteger()
        val newCount = AtomicInteger()
        val changed = AtomicBoolean()
        val m = LiveMonitor(
            { if (changed.get()) listOf("SurfaceView-old", "SurfaceView-new") else listOf("SurfaceView-old") },
            { name ->
                val n = if (name == "SurfaceView-old") {
                    if (changed.get()) oldCount.get() else oldCount.incrementAndGet()
                } else newCount.incrementAndGet() + 100
                (0..n).map { 1_000_000_000L + it * 16_666_667L }
            }, 0, 10
        )
        try {
            assertEquals("searching", m.start("game.example").state)
            val live = await(m) { it.state == "monitoring" && it.frames >= 2 }
            assertEquals(60.0, live.fps!!, 0.001)
            changed.set(true)
            val next = await(m) { it.layer == "SurfaceView-new" && it.state == "monitoring" }
            assertEquals(1, next.gaps)
            val stopped = m.stop()
            assertEquals("stopped", stopped.state)
            assertNull(stopped.fps)
            assertTrue(stopped.frames >= 2)
            Thread.sleep(50)
            assertEquals(stopped, m.current())
            m.start("game.example")
            await(m) { it.state == "monitoring" }
            m.stop()
        } finally { m.close() }
    }

    @Test fun manualModeReportsForegroundForOverlayWithoutStoppingSampling() {
        val focus = java.util.concurrent.atomic.AtomicReference<String?>("game.example")
        val n = AtomicInteger()
        val m = LiveMonitor({ listOf("SurfaceView-game.example") },
            { (0..n.incrementAndGet()).map { 1_000_000_000L + it * 16_666_667L } },
            0, 10, { focus.get() }, 10)
        try {
            m.start("game.example")
            val first = await(m) { it.state == "monitoring" && it.foregroundPackage == "game.example" }
            assertTrue(first.sampledAtNs > 0)
            focus.set("launcher.app")
            val next = await(m) { it.foregroundPackage == "launcher.app" && it.frames > first.frames }
            assertFalse(next.automatic)
            assertFalse(OverlayPolicy.visible(true,true,true,next.state,next.packageName,next.foregroundPackage,0))
            m.stop()
        } finally { m.close() }
    }

    @Test fun repeatedFailureStopsSession() {
        val m = LiveMonitor({ error("Shizuku test failure") }, { emptyList() }, 0, 10)
        try {
            m.start("game.example")
            val result = await(m) { it.state == "error" }
            assertEquals("Shizuku test failure", result.error)
            assertNull(result.fps)
        } finally { m.close() }
    }

    @Test fun stopBeforeFirstSample() {
        val calls = AtomicInteger()
        val m = LiveMonitor({ calls.incrementAndGet(); emptyList() }, { emptyList() }, 500, 10)
        try {
            m.start("game.example")
            m.stop()
            Thread.sleep(550)
            assertEquals(0, calls.get())
        } finally { m.close() }
    }
    @Test fun systemSwitchRejectsOldEpochAndRecoversAfterFailures() {
        val focus=java.util.concurrent.atomic.AtomicReference("game.first")
        val fail=AtomicBoolean(false)
        val switchAt=java.util.concurrent.atomic.AtomicLong(System.nanoTime())
        val m=LiveMonitor({pkg->if(fail.get())error("temporary service failure") else listOf(pkg)},
            {pkg->
                val step=if(pkg=="game.first")16_666_667L else 8_333_333L
                val base=switchAt.get()
                val now=System.nanoTime()
                val n=((now-base)/step).coerceAtLeast(0L)
                (maxOf(0L,n-62L)..n).map{base+it*step}
            },0,10,{focus.get()},10)
        try {
            m.startSystem()
            val first=await(m){it.packageName=="game.first"&&it.state=="monitoring"&&it.frames>=2}
            assertEquals(60.0,first.fps!!,0.001)
            switchAt.set(System.nanoTime());focus.set("game.second")
            val second=await(m){it.packageName=="game.second"&&it.state=="monitoring"}
            assertEquals(120.0,second.fps!!,0.001)
            assertEquals(1,second.gameSwitches)
            // Force rediscovery on another foreground epoch, then fail several times.
            fail.set(true);focus.set("game.third");switchAt.set(System.nanoTime())
            await(m){it.state=="unavailable"}
            Thread.sleep(100)
            assertNotEquals("error",m.current().state)
            fail.set(false)
            await(m){it.packageName=="game.third"&&it.state=="monitoring"}
        } finally {m.close()}
    }
    @Test fun systemIgnoresFailedCandidateAndUsesFreshSurface() {
        val base=System.nanoTime()
        val m=LiveMonitor({listOf("broken","working")},{name->
            if(name=="broken")error("surface was destroyed")
            val step=16_666_667L
            val n=((System.nanoTime()-base)/step).coerceAtLeast(0L)
            (maxOf(0L,n-62)..n).map{base+it*step}
        },0,10,{"game.example"},10)
        try {
            m.startSystem()
            val result=await(m){it.state=="monitoring"}
            assertEquals("working",result.layer)
            assertEquals(60.0,result.fps!!,0.001)
        } finally {m.close()}
    }
}
