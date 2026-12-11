package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class FrameEngineTransactionTest {
    private val fi=FrameEnginePolicy.Key.FI
    private val gpu=FrameEnginePolicy.Key.GPU
    private val profile=FrameEnginePolicy.Profile("com.noodlecake.altosadventure",true,false,FrameEnginePolicy.Ratio(60,120))
    private class Fake:FrameEngineTransaction.Settings,FrameEngineTransaction.Journal{
        val values=mutableMapOf<FrameEnginePolicy.Key,String?>()
        var saved:FrameEngineTransaction.Snapshot?=null
        var reject:FrameEnginePolicy.Key?=null
        var failRestore=false
        var writes=0
        override fun read(key:FrameEnginePolicy.Key)=values[key]
        override fun write(key:FrameEnginePolicy.Key,value:String?){
            check(saved!=null){"write before journal"}
            writes++
            if(key!=reject&&!(failRestore&&value==null))values[key]=value
        }
        override fun load()=saved
        override fun save(snapshot:FrameEngineTransaction.Snapshot){saved=snapshot}
        override fun clear(){saved=null}
    }
    @Test fun roundTripPreservesAbsentAndExisting(){
        val s=Fake();s.values[fi]="0:-1:0:0:0"
        val result=FrameEngineTransaction.apply(profile,23463,s,s){true}
        assertTrue(result.requested);assertNotNull(s.saved)
        assertEquals(FrameEngineTransaction.Recovery.RESTORED,FrameEngineTransaction.recover(s,s))
        assertEquals("0:-1:0:0:0",s.values[fi]);assertNull(s.values[gpu]);assertNull(s.saved)
    }
    @Test fun failedSecondWriteRollsBack(){
        val s=Fake();s.reject=gpu
        val result=FrameEngineTransaction.apply(profile,23463,s,s){true}
        assertFalse(result.requested);assertEquals(FrameEngineTransaction.Recovery.RESTORED,result.recovery)
        assertNull(s.values[fi]);assertNull(s.saved)
    }
    @Test fun externalChangeIsPreserved(){
        val s=Fake()
        FrameEngineTransaction.apply(profile,23463,s,s){true}
        s.values[fi]="1:106:123:72:144"
        assertEquals(FrameEngineTransaction.Recovery.EXTERNAL_CHANGE,FrameEngineTransaction.recover(s,s))
        assertEquals("1:106:123:72:144",s.values[fi]);assertNull(s.values[gpu])
    }
    @Test fun failedRestoreRetainsJournal(){
        val s=Fake();FrameEngineTransaction.apply(profile,23463,s,s){true}
        s.failRestore=true
        assertEquals(FrameEngineTransaction.Recovery.PENDING,FrameEngineTransaction.recover(s,s))
        assertNotNull(s.saved)
        assertTrue(runCatching{FrameEngineTransaction.apply(profile,23463,s,s){true}}.isFailure)
        s.failRestore=false
        assertEquals(FrameEngineTransaction.Recovery.RESTORED,FrameEngineTransaction.recover(s,s))
    }
    @Test fun refusesActiveVendorRequest(){
        val s=Fake();s.values[fi]="1:106:123:72:144"
        assertTrue(runCatching{FrameEngineTransaction.apply(profile,23463,s,s){true}}.isFailure)
        assertEquals(0,s.writes);assertNull(s.saved)
    }
    @Test fun foregroundChangeRollsBack(){
        val s=Fake()
        val result=FrameEngineTransaction.apply(profile,23463,s,s){s.writes==0}
        assertFalse(result.requested);assertNull(s.values[fi]);assertNull(s.saved)
    }
}
