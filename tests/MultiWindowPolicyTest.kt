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
        val focus = java.util.concurrent.atomic.AtomicReference(ForegroundObservation("com.pubg.imobile"))
        val origin = System.nanoTime()
        val monitor = LiveMonitor(
            { pkg -> listOf("SurfaceView-" + pkg) },
            { layer ->
                val step = if (layer.endsWith("com.pubg.imobile")) 16_666_667L else 33_333_333L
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
            focus.set(ForegroundParser.observation(vivoDump()))
            val floating = await { it.focusedPackage == "com.whatsapp" && it.state == "monitoring" && it.frames > first.frames + 4 }
            assertEquals("com.pubg.imobile", floating.packageName)
            assertEquals("com.pubg.imobile", floating.foregroundPackage)
            assertEquals(first.gameSwitches, floating.gameSwitches)
            assertEquals(first.layerChanges, floating.layerChanges)
            assertEquals(OverlayPolicy.DisplayMode.LIVE, OverlayPolicy.displayMode(true,true,true,
                floating.state,floating.packageName,floating.foregroundPackage,0L))
            assertEquals(60.0, floating.average!!, 0.001)
            assertEquals(listOf("com.pubg.imobile"), monitor.recordingSnapshot()!!.apps)
            focus.set(ForegroundObservation("com.pubg.imobile"))
            val closed = await { it.focusedPackage == "com.pubg.imobile" && it.frames > floating.frames }
            assertEquals(first.gameSwitches, closed.gameSwitches)
            focus.set(ForegroundParser.observation(vivoFullscreenSwitch(vivoDump())))
            val switched = await { it.packageName == "com.whatsapp" && it.state == "monitoring" }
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

    // Reduced fixture from the iQOO/OriginOS device capture. Retain actual formatting,
    // repeated task headers, per-task top-resumed records and global root focus.
    private fun vivoDump() = """
        ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
        Display #0 (activities from top to bottom):
          * Task{4c19713 #4250 type=standard A=10321:com.whatsapp} U=0 displayId=0 mode=vivofreeform sz=2 U=0 visible=true visibleRequested=true mode=vivofreeform translucent=false sz=2 isAlwaysOnTop=true}
            topResumedActivity=ActivityRecord{57145594 u0 com.whatsapp/.status.playback.StatusPlaybackActivity t4250 d0}
            * Hist  #1: ActivityRecord{57145594 u0 com.whatsapp/.status.playback.StatusPlaybackActivity t4250 d0}
              rootOfTask=false task=Task{4c19713 #4250 type=standard A=10321:com.whatsapp} U=0 displayId=0 mode=vivofreeform sz=2}
            * Hist  #0: ActivityRecord{160162101 u0 com.whatsapp/.home.ui.HomeActivity t4250 d0}
          * Task{a531428 #4248 type=standard A=10422:com.pubg.imobile} U=0 displayId=0 mode=fullscreen sz=1 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1 isAlwaysOnTop=false}
            topResumedActivity=ActivityRecord{214856324 u0 com.pubg.imobile/com.epicgames.ue4.GameActivity t4248 d0}
            * Hist  #0: ActivityRecord{214856324 u0 com.pubg.imobile/com.epicgames.ue4.GameActivity t4248 d0}
          * Task{6b1ac0 #1227 type=home} U=0 displayId=0 mode=fullscreen sz=1 U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1 isAlwaysOnTop=false}
            * Task{4113f9 #1228 type=undefined I=com.android.launcher3/com.bbk.launcher2.Launcher} U=0 rootTaskId=1227 displayId=0 mode=fullscreen sz=1 U=0 rootTaskId=1227 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1 isAlwaysOnTop=false}
              * Hist  #0: ActivityRecord{223630365 u0 com.android.launcher3/com.bbk.launcher2.Launcher t1228 d0}
            VivoFreeformTask{ name=Task{4c19713 #4250 type=standard A=10321:com.whatsapp} U=0 displayId=0 mode=vivofreeform sz=2} Type=NORMAL Scale=0.50555557 DisplayBounds=Rect(1781, 100 - 2418, 1160) isLandscapeFreeformMode=false isMiniWindowState=false}
          ResumedActivity: ActivityRecord{57145594 u0 com.whatsapp/.status.playback.StatusPlaybackActivity t4250 d0}
          topDisplayFocusedRootTask=Task{4c19713 #4250 type=standard A=10321:com.whatsapp} U=0 displayId=0 mode=vivofreeform sz=2}
              * Task{4c19713 #4250 type=standard A=10321:com.whatsapp} U=0 displayId=0 mode=vivofreeform sz=2 U=0 visible=true visibleRequested=true mode=vivofreeform translucent=false sz=2 isAlwaysOnTop=true}
              * Task{a531428 #4248 type=standard A=10422:com.pubg.imobile} U=0 displayId=0 mode=fullscreen sz=1 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1 isAlwaysOnTop=false}
    """.trimIndent()

    private fun vivoFullscreenSwitch(raw: String) = raw.replace("mode=vivofreeform", "mode=fullscreen")
        .replace("visible=true visibleRequested=true mode=fullscreen translucent=false sz=1 isAlwaysOnTop=false}",
            "visible=false visibleRequested=false mode=fullscreen translucent=false sz=1 isAlwaysOnTop=false}")

    @Test fun vivoRealDumpSeparatesRootFocusAndPrimaryOnBothRoutes() {
        val raw = vivoDump()
        val expected = ForegroundObservation("com.whatsapp", "com.pubg.imobile")
        assertEquals(expected, ForegroundParser.observation(raw))
        val filtered = raw.lineSequence().mapNotNull(ForegroundParser::retainedLine).joinToString("\n")
        assertEquals(expected, ForegroundParser.observation(filtered))
        assertTrue(filtered.contains("topDisplayFocusedRootTask="))
        assertTrue(filtered.contains("* Hist  #0:"))
        assertEquals("com.whatsapp", ForegroundParser.packageName(raw))
        assertEquals(expected, ForegroundParser.observation(raw.lineSequence().filterNot {
            it.trimStart().startsWith("ResumedActivity:")
        }.joinToString("\n")))
        assertEquals(expected, ForegroundParser.observation(raw.lineSequence().filterNot {
            it.trimStart().startsWith("topDisplayFocusedRootTask=")
        }.joinToString("\n")))
        assertNull(ForegroundParser.observation(raw.lineSequence().filterNot {
            it.trimStart().startsWith("ResumedActivity:") || it.trimStart().startsWith("topDisplayFocusedRootTask=")
        }.joinToString("\n")).primaryPackage)
    }

    @Test fun vivoFullscreenTransitionAndIncompleteEvidence() {
        val raw = vivoDump()
        assertEquals(ForegroundObservation("com.whatsapp"), ForegroundParser.observation(vivoFullscreenSwitch(raw)))
        for (broken in listOf(
            raw.replace("visible=true visibleRequested=true mode=fullscreen", "visible=false visibleRequested=false mode=fullscreen"),
            raw.replace("visible=true visibleRequested=true mode=fullscreen", "visibleRequested=true mode=fullscreen"),
            raw.replace("displayId=0 mode=fullscreen sz=1 U=0 visible=true", "displayId=1 mode=fullscreen sz=1 U=0 visible=true"),
            raw + "\n * Task{abc #999 type=standard} mode=fullscreen visible=true displayId=0\n * Hist  #0: ActivityRecord{abc u0 other.example/.Main t999 d0}",
            raw + "\n topDisplayFocusedRootTask=Task{abc #999 type=standard}",
            raw + "\n * Task{a531428 #4248 type=standard} mode=fullscreen visible=false displayId=0",
            raw + "\n * Task{bad #1 [line clipped]"
        )) {
            assertNull(ForegroundParser.observation(broken).primaryPackage)
            assertNull(ForegroundParser.observation(broken.lineSequence().mapNotNull(ForegroundParser::retainedLine).joinToString("\n")).primaryPackage)
        }
        assertEquals(ForegroundObservation(null, screenBlocked = true), ForegroundParser.observation(raw + "\n mKeyguardShowing=true"))
    }

    @Test fun vivoFocusChangesPreserveGameEpochUntilFullscreenSwitch() {
        val raw = vivoDump()
        val gate = ForegroundGate(100L)
        gate.updateObservation(ForegroundObservation("com.pubg.imobile"), 10L)
        val before = gate.current(11L)
        gate.updateObservation(ForegroundParser.observation(raw), 20L)
        val during = gate.current(21L)
        assertEquals(before.epoch, during.epoch)
        assertEquals(before.changedAt, during.changedAt)
        assertEquals("com.pubg.imobile", during.packageName)
        assertEquals("com.whatsapp", during.focusedPackage)
        gate.updateObservation(ForegroundParser.observation(vivoFullscreenSwitch(raw)), 30L)
        assertEquals(before.epoch + 1, gate.current(31L).epoch)
        assertEquals("com.whatsapp", gate.current(31L).packageName)
        assertNull(gate.current(131L).packageName)
    }

    @Test fun focusedRootCanContainAResumedSplitScreenChild() {
        val raw = """
          * Task{root #1 type=undefined} mode=fullscreen visible=true displayId=0
          * Task{child #2 type=standard} rootTaskId=1 mode=multi-window visible=true displayId=0
          topResumedActivity=ActivityRecord{abc u0 split.example/.Main t2 d0}
          ResumedActivity: ActivityRecord{abc u0 split.example/.Main t2 d0}
          topDisplayFocusedRootTask=Task{root #1 type=undefined}
        """.trimIndent()
        assertEquals("split.example", ForegroundParser.observation(raw).primaryPackage)
    }
}
