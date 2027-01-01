package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class EnhancedTouchTest {
    private class Fake:EnhancedTouchControl.IO{
        var state="0";var gameName="";var cap=1;var ignore=false
        val calls=mutableListOf<Int>()
        override fun status()=state
        override fun game()=gameName
        override fun capability()=cap
        override fun mode(value:Int){calls.add(value);if(!ignore)state=if(value==0)"0" else "1"}
    }
    @Test fun manualOnOffAcrossBackendInstances(){
        val io=Fake()
        EnhancedTouchControl.set(io,true)
        assertEquals("1",io.state);assertEquals(listOf(1),io.calls)
        EnhancedTouchControl.set(io,false)
        assertEquals("0",io.state);assertEquals(listOf(1,0),io.calls)
        EnhancedTouchControl.set(io,false);assertEquals(listOf(1,0),io.calls)
        io.cap=2;EnhancedTouchControl.set(io,true)
        assertEquals(listOf(1,0,2),io.calls)
    }
    @Test fun blocksUnsupportedUnknownExternalAndGameStates(){
        val io=Fake()
        io.cap=0;assertTrue(runCatching{EnhancedTouchControl.set(io,true)}.isFailure)
        io.cap=1;io.state="?";assertTrue(runCatching{EnhancedTouchControl.set(io,true)}.isFailure)
        io.state="1";assertTrue(runCatching{EnhancedTouchControl.set(io,true)}.isFailure)
        io.gameName="a.b";assertTrue(runCatching{EnhancedTouchControl.set(io,false)}.isFailure)
        assertTrue(io.calls.isEmpty())
    }
    @Test fun rejectsReadbackMismatch(){
        val io=Fake();io.ignore=true
        assertTrue(runCatching{EnhancedTouchControl.set(io,true)}.isFailure)
        assertEquals(listOf(1),io.calls);assertEquals("0",io.state)
        io.state="1"
        assertTrue(runCatching{EnhancedTouchControl.set(io,false)}.isFailure)
        assertEquals("1",io.state)
    }
    @Test fun hardwareCompatibilityDoesNotDependOnFirmware(){
        assertTrue(EnhancedTouchPolicy.knownHardware("I2405","SM8735","sun"))
        assertFalse(EnhancedTouchPolicy.knownHardware("I2501","SM8850","canoe"))
        assertFalse(EnhancedTouchPolicy.knownHardware("I2405","SM8850","sun"))
    }
    @Test fun exactDeviceParcelContract(){
        assertEquals(1,EnhancedTouchPolicy.capability("Result: Parcel(\t00000000 00000001   '........')"))
        EnhancedTouchPolicy.checkSetter("Result: Parcel(\t00000000    '....')")
        assertTrue(runCatching{EnhancedTouchPolicy.capability("Result: Parcel(ffffffff 00000001 '........')")}.isFailure)
        assertTrue(runCatching{EnhancedTouchPolicy.checkSetter("Result: Parcel(00000000 00000001 '........')")}.isFailure)
        assertTrue(runCatching{EnhancedTouchPolicy.checkSetter("Security exception")}.isFailure)
    }
    @Test fun legacyRecoveryContracts(){
        val p=RetiredTouchProfilePolicy
        val key=RetiredTouchProfilePolicy.Key.GAMES
        p.checkedChange(key,"a.b#0,c.d#1","a.b#1")
        p.preserveOriginalGames("a.b#1","a.b#0,c.d#1")
        p.checkedChange(key,"a.b#1",null)
        assertTrue(runCatching{p.preserveOriginalGames("z.x#1","a.b#0")}.isFailure)
        assertFalse(p.valid(key,"a.b#0,a.b#1"))
        assertFalse(p.valid(RetiredTouchProfilePolicy.Key.TUNING,"1,7,7,7"))
        assertEquals("null",p.listedValue("vivo_sync_enabled_def=null",RetiredTouchProfilePolicy.Key.DEFAULT))
    }
}
