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
}
