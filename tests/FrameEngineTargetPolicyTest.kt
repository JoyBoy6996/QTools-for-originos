package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class FrameEngineTargetPolicyTest {
    @Test fun focusedRootDisambiguatesResumedActivities(){
        val dump="""
            * Task{a #12 type=standard} mode=fullscreen visible=true displayId=0
            topResumedActivity=ActivityRecord{a u0 game.first/.Main t12}
            * Task{b #13 type=standard} mode=fullscreen visible=false displayId=0
            topResumedActivity=ActivityRecord{b u0 game.second/.Main t13}
            topDisplayFocusedRootTask=Task{a #12 type=standard}
        """.trimIndent()
        assertEquals("game.first",FrameEngineTargetPolicy.parse(dump).pkg)
    }
    @Test fun legacyDisplayResumedActivityWinsOverPerTaskRecord(){
        assertEquals("game.second",FrameEngineTargetPolicy.parse("""
            topResumedActivity=ActivityRecord{a u0 game.first/.Main t12}
            ResumedActivity: ActivityRecord{b u0 game.second/.Main t13}
        """.trimIndent()).pkg)
    }
    @Test fun floatingWindowKeepsVisibleFullscreenGame(){
        val dump="""
            * Task{a #12 type=standard} mode=fullscreen visible=true displayId=0
            * Hist #0: ActivityRecord{a u0 game.first/.Main t12}
            topResumedActivity=ActivityRecord{a u0 game.first/.Main t12}
            * Task{b #13 type=standard} mode=vivofreeform visible=true displayId=0
            * Hist #0: ActivityRecord{b u0 chat.app/.Main t13}
            topResumedActivity=ActivityRecord{b u0 chat.app/.Main t13}
            topDisplayFocusedRootTask=Task{b #13 type=standard}
        """.trimIndent()
        assertEquals("game.first",FrameEngineTargetPolicy.parse(dump).pkg)
    }
    @Test fun rejectsMissingAmbiguousNonOwnerAndSecondaryDisplay(){
        assertNull(FrameEngineTargetPolicy.parse("").pkg)
        assertNull(FrameEngineTargetPolicy.parse("topResumedActivity=null").pkg)
        assertNull(FrameEngineTargetPolicy.parse("""
            topResumedActivity=ActivityRecord{a u0 game.first/.Main t12}
            topResumedActivity=ActivityRecord{b u0 game.second/.Main t13}
        """.trimIndent()).pkg)
        assertTrue(FrameEngineTargetPolicy.parse("topResumedActivity=ActivityRecord{a u10 game.first/.Main t12}").blocked)
        assertTrue(FrameEngineTargetPolicy.parse("""
            * Task{a #12 type=standard} mode=fullscreen visible=true displayId=2
            topResumedActivity=ActivityRecord{a u0 game.first/.Main t12}
        """.trimIndent()).blocked)
        assertTrue(FrameEngineTargetPolicy.parse("mKeyguardShowing=true").blocked)
    }
    @Test fun graceIsBoundedAndRequiresSameProcess(){
        assertTrue(FrameEngineTargetPolicy.retainUnknown(6000,1000,true))
        assertFalse(FrameEngineTargetPolicy.retainUnknown(6001,1000,true))
        assertFalse(FrameEngineTargetPolicy.retainUnknown(1001,1000,false))
        assertFalse(FrameEngineTargetPolicy.retainUnknown(1000,-1,true))
    }
    @Test fun exactProcessSelectionAndRetryBackoff(){
        assertEquals(12,FrameEngineTargetPolicy.choosePid(listOf(12,13),12))
        assertNull(FrameEngineTargetPolicy.choosePid(listOf(12,13),null))
        assertEquals(12,FrameEngineTargetPolicy.choosePid(listOf(12,12),null))
        assertNull(FrameEngineTargetPolicy.choosePid(listOf(0,1),null))
        assertEquals(5000L,FrameEngineTargetPolicy.retryDelay(1))
        assertEquals(10000L,FrameEngineTargetPolicy.retryDelay(2))
        assertEquals(30000L,FrameEngineTargetPolicy.retryDelay(100))
    }
}
