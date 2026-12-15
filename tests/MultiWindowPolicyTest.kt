package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class MultiWindowPolicyTest {
    private fun dump(mode: String = "freeform", gameVisible: Boolean = true, extra: String = "") = """
        ACTIVITY MANAGER ACTIVITIES
        * Task{abc #10 type=standard visible=$gameVisible mode=fullscreen}
          * Hist #0: ActivityRecord{abc u0 game.example/.Main t10}
        * Task{def #11 type=standard visible=true mode=$mode}
          * Hist #0: ActivityRecord{def u0 chat.example/.Chat t11}
        topResumedActivity=ActivityRecord{def u0 chat.example/.Chat t11}
        $extra
    """.trimIndent()

    @Test fun freeformFocusKeepsVisibleFullscreenPrimary() {
        val raw = dump()
        assertEquals(ForegroundObservation("chat.example", "game.example"), ForegroundParser.observation(raw))
        assertEquals(ForegroundParser.observation(raw), ForegroundParser.observation(raw.lineSequence().mapNotNull(ForegroundParser::retainedLine).joinToString("\n")))
        assertEquals("game.example", ForegroundParser.observation(dump("pinned")).primaryPackage)
        assertEquals("game.example", ForegroundParser.observation(dump("5")).primaryPackage)
    }

    @Test fun fullscreenSwitchAndUnknownVisibilityAreNotSticky() {
        assertEquals("chat.example", ForegroundParser.observation(dump("fullscreen", false)).primaryPackage)
        assertNull(ForegroundParser.observation(dump(gameVisible = false)).primaryPackage)
        assertNull(ForegroundParser.observation(dump(extra = "mKeyguardShowing=true")).primaryPackage)
        assertEquals("chat.example", ForegroundParser.observation("topResumedActivity=ActivityRecord{def u0 chat.example/.Chat t11}").primaryPackage)
    }

    @Test fun focusChangesDoNotResetPrimaryEpoch() {
        val gate = ForegroundGate(100L)
        gate.updateObservation(ForegroundObservation("game.example"), 10L)
        val first = gate.current(11L)
        gate.updateObservation(ForegroundObservation("chat.example", "game.example"), 20L)
        val floating = gate.current(21L)
        assertEquals(first.epoch, floating.epoch)
        assertEquals(first.changedAt, floating.changedAt)
        assertEquals("chat.example", floating.focusedPackage)
        assertEquals("game.example", floating.packageName)
        gate.updateObservation(ForegroundObservation("chat.example"), 30L)
        assertTrue(gate.current(31L).epoch > first.epoch)
        assertEquals("chat.example", gate.current(31L).packageName)
        assertNull(gate.current(131L).focusedPackage)
    }

    @Test fun systemMonitorKeepsGameThroughFloatingFocusAndSwitchesFullscreen() {
        val focus = java.util.concurrent.atomic.AtomicReference(ForegroundObservation("game.example"))
        val origin = System.nanoTime()
        val monitor = LiveMonitor(
            { pkg -> listOf("SurfaceView-" + pkg) },
            { layer ->
                val step = if (layer.endsWith("game.example")) 16_666_667L else 33_333_333L
                val last = (System.nanoTime() - origin) / step
                (maxOf(0L, last-60)..last).map { origin + it * step }
            }, initialDelayMs = 0, intervalMs = 10, foregroundIntervalMs = 10,
            windowProbe = { focus.get() }
        )
        fun await(predicate: (MonitorSnapshot) -> Boolean): MonitorSnapshot {
            val deadline = System.nanoTime() + 5_000_000_000L
            while (System.nanoTime() < deadline) {
                val s = monitor.current()
                if (predicate(s)) return s
                Thread.sleep(5)
            }
            error("Timed out: " + monitor.current())
        }
        try {
            monitor.startSystem()
            val first = await { it.state == "monitoring" && it.frames >= 4 }
            monitor.recordingStart(0)
            focus.set(ForegroundObservation("chat.example", "game.example"))
            val floating = await { it.focusedPackage == "chat.example" && it.state == "monitoring" && it.frames > first.frames + 4 }
            assertEquals("game.example", floating.packageName)
            assertEquals("game.example", floating.foregroundPackage)
            assertEquals(first.gameSwitches, floating.gameSwitches)
            assertEquals(first.layerChanges, floating.layerChanges)
            assertEquals(OverlayPolicy.DisplayMode.LIVE, OverlayPolicy.displayMode(true,true,true,
                floating.state,floating.packageName,floating.foregroundPackage,0L))
            assertEquals(60.0, floating.average!!, 0.001)
            assertEquals(listOf("game.example"), monitor.recordingSnapshot()!!.apps)
            focus.set(ForegroundObservation("game.example"))
            val closed = await { it.focusedPackage == "game.example" && it.frames > floating.frames }
            assertEquals(first.gameSwitches, closed.gameSwitches)
            focus.set(ForegroundObservation("chat.example"))
            val switched = await { it.packageName == "chat.example" && it.state == "monitoring" }
            assertEquals(first.gameSwitches + 1, switched.gameSwitches)
            assertEquals(30.0, switched.average!!, 0.001)
        } finally { monitor.close() }
    }

    @Test fun topResumedDisambiguatesMultiResumeAndClippedEvidenceFailsClosed() {
        val extra = """
            ResumedActivity: ActivityRecord{abc u0 game.example/.Main t10}
            ResumedActivity: ActivityRecord{def u0 chat.example/.Chat t11}
        """.trimIndent()
        assertEquals(ForegroundObservation("chat.example", "game.example"), ForegroundParser.observation(dump(extra = extra)))
        val clipped = dump().replace("visible=true mode=fullscreen}", "visible=true mode=fullscreen[line clipped]")
        val retained = clipped.lineSequence().mapNotNull(ForegroundParser::retainedLine).joinToString("\n")
        assertNull(ForegroundParser.observation(retained).primaryPackage)
        val requestedOnly = dump().replace("visible=true mode=fullscreen", "visibleRequested=true mode=fullscreen")
        assertNull(ForegroundParser.observation(requestedOnly).primaryPackage)
    }

    @Test fun automaticGameModeRetainsOnlyVerifiedVisibleTarget() {
        val focus = java.util.concurrent.atomic.AtomicReference(ForegroundObservation("game.example"))
        val origin = System.nanoTime()
        val m = LiveMonitor(
            { pkg -> listOf("SurfaceView-" + pkg) },
            {
                val step = 16_666_667L
                val last = (System.nanoTime()-origin)/step
                (maxOf(0L,last-60)..last).map { origin + it*step }
            }, initialDelayMs=0, intervalMs=10, foregroundIntervalMs=10,
            windowProbe={focus.get()}
        )
        fun await(predicate:(MonitorSnapshot)->Boolean):MonitorSnapshot {
            val deadline=System.nanoTime()+5_000_000_000L
            while(System.nanoTime()<deadline){
                val s=m.current()
                if(predicate(s))return s
                Thread.sleep(5)
            }
            error("Timed out: "+m.current())
        }
        try {
            m.startAuto(setOf("game.example"))
            val first=await{it.state=="monitoring"&&it.frames>=3}
            focus.set(ForegroundParser.observation(dump()))
            val floating=await{it.focusedPackage=="chat.example"&&it.state=="monitoring"&&it.frames>first.frames}
            assertEquals("game.example",floating.packageName)
            assertEquals(0,floating.gameSwitches)
            focus.set(ForegroundParser.observation(dump(gameVisible=false)))
            val paused=await{it.state=="paused"}
            assertNull(paused.fps)
            focus.set(ForegroundObservation(null,screenBlocked=true))
            assertNull(await{it.state=="paused"&&it.focusedPackage==null}.fps)
            focus.set(ForegroundObservation("game.example"))
            val resumed=await{it.state=="monitoring"&&it.frames>paused.frames}
            assertEquals(0,resumed.gameSwitches)
            assertEquals("game.example",resumed.packageName)
        } finally {m.close()}
    }

    @Test fun ambiguousVisibleFullscreenTasksFailClosed() {
        val extra = """
            * Task{xyz #12 type=standard visible=true mode=fullscreen}
              * Hist #0: ActivityRecord{xyz u0 other.example/.Main t12}
        """.trimIndent()
        assertNull(ForegroundParser.observation(dump(extra = extra)).primaryPackage)
    }
}
