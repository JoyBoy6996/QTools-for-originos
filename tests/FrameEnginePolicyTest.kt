package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class FrameEnginePolicyTest {
    private val p=FrameEnginePolicy
    private val profile=FrameEnginePolicy.Profile("com.noodlecake.altosadventure",true,true,FrameEnginePolicy.Ratio(60,120))
    @Test fun exactSolCubeRequests(){
        val m=p.request(profile,23463)
        assertEquals("1:3:23463:60:120",m[FrameEnginePolicy.Key.FI])
        assertEquals("com.noodlecake.altosadventure_0_23463_1_30_60_120",m[FrameEnginePolicy.Key.GPU])
        assertEquals("2",m[FrameEnginePolicy.Key.SR])
        assertEquals("1",m[FrameEnginePolicy.Key.VSR])
    }
    @Test fun nativeObservedOnly(){
        val native=profile.copy(pkg="com.pubg.imobile",sr=false,ratio=FrameEnginePolicy.Ratio(72,144),backend=FrameEnginePolicy.Backend.NATIVE_106)
        assertEquals(mapOf(FrameEnginePolicy.Key.FI to "1:106:10893:72:144"),p.request(native,10893))
        assertTrue(runCatching{p.request(native.copy(pkg=profile.pkg),42)}.isFailure)
    }
    @Test fun rejectsMalformedAndUnknownRatios(){
        assertTrue(runCatching{p.request(profile.copy(pkg="a.b;id"),42)}.isFailure)
        assertTrue(runCatching{p.request(profile.copy(ratio=FrameEnginePolicy.Ratio(60,240)),42)}.isFailure)
        assertTrue(runCatching{p.request(profile,0)}.isFailure)
    }
    @Test fun thermalHysteresisAndUnknown(){
        val t=FrameEnginePolicy.Thermal()
        assertTrue(t.paused(false,450));assertTrue(t.paused(true,430))
        assertFalse(t.paused(true,420));assertFalse(t.paused(false,440))
        assertTrue(t.paused(false,null));assertFalse(t.copy(enabled=false).paused(true,null))
    }
}
