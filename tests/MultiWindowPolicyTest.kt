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

    @Test fun ambiguousVisibleFullscreenTasksFailClosed() {
        val extra = """
            * Task{xyz #12 type=standard visible=true mode=fullscreen}
              * Hist #0: ActivityRecord{xyz u0 other.example/.Main t12}
        """.trimIndent()
        assertNull(ForegroundParser.observation(dump(extra = extra)).primaryPackage)
    }
}
