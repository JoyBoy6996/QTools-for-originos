package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class RefreshRateTest {
    private class Fake:RefreshRatePolicy.Store,RefreshRatePolicy.Votes{
        val calls=mutableListOf<String>()
        var current:RefreshRatePolicy.State?=null
        var acquireOk=true
        var releaseOk=true
        override fun save(state:RefreshRatePolicy.State){current=state;calls.add("save:"+state.pending)}
        override fun acquire(handle:Long,rate:Int):Boolean{calls.add("acquire:$handle:$rate");return acquireOk}
        override fun release(handle:Long):Boolean{calls.add("release:$handle");return releaseOk}
    }
    private val start=RefreshRatePolicy.State(100000000L,100000001L)
    @Test fun modesMatchSourcePresets(){
        assertEquals(listOf(60,120),RefreshRatePolicy.supported(listOf(59.94,120.0,165.0,24.0,Double.NaN)))
        assertTrue(RefreshRatePolicy.supported(emptyList()).isEmpty())
    }
    @Test fun acquirePrecedesReleaseAndPersists(){
        val f=Fake();val next=RefreshRatePolicy.apply(start,120,listOf(120),f,f)
        assertEquals(listOf("save:apply","acquire:100000001:120","save:cleanup","release:100000000","save:"),f.calls)
        assertEquals(120,next.selected);assertEquals(1,next.index);assertEquals("",next.pending)
        f.calls.clear();val again=RefreshRatePolicy.apply(next,60,listOf(60),f,f)
        assertEquals(0,again.index);assertTrue(f.calls.contains("acquire:100000000:60"))
    }
    @Test fun invalidModeNeverWrites(){
        val f=Fake()
        try{RefreshRatePolicy.apply(start,144,listOf(120),f,f);fail("Expected unsupported rate")}catch(_:IllegalArgumentException){}
        assertTrue(f.calls.isEmpty())
    }
    @Test fun failedAcquireRetainsRecoveryAndNoOldRelease(){
        val f=Fake();f.acquireOk=false
        val state=RefreshRatePolicy.apply(start,90,listOf(90),f,f)
        assertEquals("apply",state.pending);assertFalse(f.calls.any{it.startsWith("release")})
        assertFalse(RefreshRatePolicy.bootEligible(state.copy(boot=true,selected=60)))
    }
    @Test fun failedReleaseRequiresReset(){
        val f=Fake();f.releaseOk=false
        val state=RefreshRatePolicy.apply(start,120,listOf(120),f,f)
        assertEquals("cleanup",state.pending)
        try{RefreshRatePolicy.apply(state,60,listOf(60),f,f);fail("Expected recovery gate")}catch(_:IllegalStateException){}
        val failed=RefreshRatePolicy.reset(state,f,f);assertEquals("reset",failed.pending)
        f.releaseOk=true;val reset=RefreshRatePolicy.reset(failed,f,f)
        assertEquals(0,reset.selected);assertEquals("",reset.pending)
        assertTrue(f.calls.contains("release:100000000"));assertTrue(f.calls.contains("release:100000001"))
    }
    @Test fun bootRequiresOptInAndCleanState(){
        assertFalse(RefreshRatePolicy.bootEligible(start.copy(selected=120)))
        assertTrue(RefreshRatePolicy.bootEligible(start.copy(selected=120,boot=true)))
        assertFalse(RefreshRatePolicy.bootEligible(start.copy(selected=120,boot=true,pending="reset")))
        assertFalse(RefreshRatePolicy.bootEligible(start.copy(boot=true)))
    }
}
