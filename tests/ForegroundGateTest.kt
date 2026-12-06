package com.qstats.originos

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ForegroundGateTest {
    @Test fun parseModernAndLegacyResumedRecords() {
        assertEquals("com.kiloo.subwaysurf", ForegroundParser.packageName("""
            * Task{123 #12 type=standard}
            topResumedActivity=ActivityRecord{abc u0 com.kiloo.subwaysurf/.Main t12}
        """))
        assertEquals("com.noodlecake.altosadventure", ForegroundParser.packageName(
            "mResumedActivity: ActivityRecord{abc u0 com.noodlecake.altosadventure/com.unity3d.player.UnityPlayerActivity t3}"))
    }

    @Test fun preferGlobalAndRejectAmbiguousOrMissingFocus() {
        assertEquals("game.second", ForegroundParser.packageName("""
            topResumedActivity=ActivityRecord{abc u0 game.first/.Main t1}
            ResumedActivity: ActivityRecord{def u0 game.second/.Main t2}
        """))
        assertNull(ForegroundParser.packageName("""
            mResumedActivity: ActivityRecord{abc u0 game.first/.Main t1}
            mResumedActivity: ActivityRecord{def u0 game.second/.Main t2}
        """))
        assertNull(ForegroundParser.packageName("""
            topResumedActivity=null
            mResumedActivity: ActivityRecord{abc u0 game.first/.Main t1}
        """))
        assertNull(ForegroundParser.packageName("ActivityRecord{abc u0 game.first/.Main t1}"))
    }

    @Test fun staleObservationsExpireAndReturnChangesEpoch() {
        val gate = ForegroundGate(100L)
        assertNull(gate.current(10L).packageName)
        gate.update("game.first", 20L)
        val initial = gate.current(25L)
        assertEquals("game.first", initial.packageName)
        gate.update("game.first", 50L)
        assertEquals(initial.epoch, gate.current(55L).epoch)
        assertNull(gate.current(151L).packageName)
        gate.update("game.first", 160L)
        assertTrue(gate.current(161L).epoch > initial.epoch)
        gate.update("launcher.app", 170L)
        gate.update("game.first", 180L)
        assertTrue(gate.current(181L).epoch > initial.epoch + 1)
    }

    private fun await(monitor: LiveMonitor, predicate: (MonitorSnapshot) -> Boolean): MonitorSnapshot {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            val state = monitor.current()
            if (predicate(state)) return state
            Thread.sleep(5)
        }
        error("Timed out: " + monitor.current())
    }

    @Test fun autoWaitPauseResumeAndSwitchWithoutMixingStats() {
        val focus = AtomicReference<String?>("launcher.app")
        val reads = AtomicInteger()
        val frameA = AtomicInteger()
        val frameB = AtomicInteger()
        val m = LiveMonitor(
            { listOf("SurfaceView-" + it) },
            { layer ->
                reads.incrementAndGet()
                val first = layer.endsWith("game.first")
                val end = if (first) frameA.incrementAndGet() else frameB.incrementAndGet()
                val step = if (first) 16_666_667L else 6_944_444L
                (maxOf(0,end-62)..end).map { 1_000_000_000L + it * step }
            }, 0, 10, { focus.get() }, 10
        )
        try {
            m.startAuto(setOf("game.first","game.second"))
            await(m) { it.state == "waiting_game" && it.foregroundPackage == "launcher.app" }
            assertEquals(0,reads.get())
            focus.set("game.first")
            val first = await(m) { it.packageName == "game.first" && it.state == "monitoring" && it.frames >= 4 }
            assertEquals(60.0,first.average!!,0.001)
            focus.set("launcher.app")
            val paused = await(m) { it.state == "paused" && it.foregroundPackage == "launcher.app" }
            assertNull(paused.fps)
            assertEquals("SurfaceView-game.first",paused.lastRenderingLayer)
            assertTrue(paused.frames >= first.frames)
            val readCount = reads.get()
            Thread.sleep(50)
            assertEquals(readCount,reads.get())
            assertEquals(paused.frames,m.current().frames)
            focus.set("game.first")
            await(m) { it.state == "monitoring" && it.frames > paused.frames }
            focus.set("game.second")
            val second = await(m) { it.state == "monitoring" && it.packageName == "game.second" }
            assertEquals(1,second.gameSwitches)
            val archived = m.completedSince(-1, 1).single()
            assertEquals("game.first", archived.packageName)
            assertTrue(archived.frames >= paused.frames)
            assertEquals(60.0, archived.average!!, 0.001)
            assertTrue(m.completedSince(0, 1).isEmpty())
            assertEquals("SurfaceView-game.second",second.lastRenderingLayer)
            assertEquals(144.0,second.average!!,0.001)
            assertTrue(second.frames < paused.frames)
            assertEquals("stopped",m.stop().state)
        } finally { m.close() }
    }
}
