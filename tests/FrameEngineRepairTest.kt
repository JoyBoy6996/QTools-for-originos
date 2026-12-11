package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class FrameEngineRepairTest {
    private val fi=FrameEnginePolicy.Key.FI
    private val gpu=FrameEnginePolicy.Key.GPU
    private val sr=FrameEnginePolicy.Key.SR
    private class Fake:FrameEngineTransaction.Settings{
        val values=mutableMapOf<FrameEnginePolicy.Key,String?>()
        var writes=0
        var reject=false
        override fun read(key:FrameEnginePolicy.Key)=values[key]
        override fun write(key:FrameEnginePolicy.Key,value:String?){writes++;if(!reject)values[key]=value}
    }
    private val entry=FrameEngineTransaction.Entry(fi,null,"1:3:42:60:120")
    @Test fun repeatedInactiveResetsAreRepaired(){
        val f=Fake()
        repeat(8){
            f.values[fi]="0:-1:42:0:0"
            assertEquals(FrameEngineRepair.State.REAPPLIED,FrameEngineRepair.check(f,listOf(entry)){true}.state)
            assertEquals(entry.requested,f.values[fi])
        }
        assertEquals(8,f.writes)
    }
    @Test fun activeForeignRequestIsNeverOverwritten(){
        val f=Fake();f.values[fi]="1:106:99:72:144"
        assertEquals(FrameEngineRepair.State.CONFLICT,FrameEngineRepair.check(f,listOf(entry)){true}.state)
        assertEquals(0,f.writes)
    }
    @Test fun gpuPerProcessOffAndSrResetAreRepaired(){
        val f=Fake();f.values[gpu]="game.test_0_42_0_-1_-1_-1";f.values[sr]="0"
        val entries=listOf(FrameEngineTransaction.Entry(gpu,null,"game.test_0_42_1_30_60_120"),FrameEngineTransaction.Entry(sr,"0","2"))
        assertEquals(FrameEngineRepair.State.REAPPLIED,FrameEngineRepair.check(f,entries){true}.state)
        assertEquals(2,f.writes)
    }
    @Test fun interruptedOrRejectedWritesAreDistinct(){
        val f=Fake()
        assertEquals(FrameEngineRepair.State.INTERRUPTED,FrameEngineRepair.check(f,listOf(entry)){false}.state)
        assertEquals(0,f.writes)
        f.reject=true
        assertEquals(FrameEngineRepair.State.FAILED,FrameEngineRepair.check(f,listOf(entry)){true}.state)
    }
    @Test fun matchedDoesNotRewrite(){
        val f=Fake();f.values[fi]=entry.requested
        assertEquals(FrameEngineRepair.State.MATCHED,FrameEngineRepair.check(f,listOf(entry)){true}.state)
        assertEquals(0,f.writes)
    }
}
