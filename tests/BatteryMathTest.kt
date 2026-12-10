package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class BatteryMathTest{
    private fun s(t:Long,u:Long,p:Int,c:Double,w:Double,plug:Boolean=false,on:Boolean=false)=BatteryMath.Sample(t,u,t,p,c,w,35.0,plug,on)
    @Test fun sleepAndEnergy(){
        val d=BatteryMath.delta(s(0,0,80,4000.0,-3.0),s(30000,5000,79,3990.0,-3.0))!!
        assertEquals(25000L,d.sleepMs);assertEquals(30000L,d.offMs);assertEquals(0.025,d.energyWh!!,0.00001);assertEquals(10.0,d.dischargeMah!!,0.001)
    }
    @Test fun gapsAndTransitions(){
        assertNull(BatteryMath.delta(s(0,0,80,4000.0,-3.0),s(1000,1000,80,4000.0,3.0,true)))
        assertNull(BatteryMath.delta(s(1000,1000,80,4000.0,-3.0),s(0,0,80,4000.0,-3.0)))
        assertNull(BatteryMath.delta(s(0,0,80,4000.0,-3.0),s(3600000,1000,79,3990.0,-3.0))!!.energyWh)
        assertNull(BatteryMath.delta(s(0,0,80,4000.0,-3.0,on=true),s(3600000,1000,79,3990.0,-3.0)))
        assertNull(BatteryMath.delta(s(0,0,80,4000.0,-3.0),s(1000,1000,81,4010.0,3.0))!!.usedPct)
    }
    @Test fun recentEtaAndRetention(){
        assertEquals(50*86400000L,100*86400000L-BatteryMath.retentionCutoff(100*86400000L))
        assertEquals(3000000L,BatteryMath.chargeEta(listOf(0L to 45,300000L to 50),50,100))
        assertNull(BatteryMath.chargeEta(listOf(0L to 49,1000L to 50),50,100))
        assertNull(BatteryMath.chargeEta(listOf(0L to 45,300000L to 50),53,100))
        assertNull(BatteryMath.chargeEta(listOf(0L to 45,350000L to 49,300000L to 50),50,100))
    }
    @Test fun monitoringMigrationAndRefresh(){
        for(mode in listOf("efficient","manual","continuous"))assertEquals("continuous",BatteryMath.monitoringMode(mode))
        for(mode in listOf("off",null,"unknown"))assertEquals("off",BatteryMath.monitoringMode(mode))
        assertEquals(30000L,BatteryMath.refreshDelay(true,true))
        assertNull(BatteryMath.refreshDelay(false,true))
        assertNull(BatteryMath.refreshDelay(true,false))
    }
    @Test fun fractionalDrainAndFallback(){
        val d=BatteryMath.drain(810000.0,0.0,true,40.0,true,3400.0)
        assertEquals("counter",d.source);assertEquals(5.2287581699,d.rate!!,0.0001)
        assertEquals("No 1% drop",BatteryMath.drain(810000.0,0.0,true,40.0,true,null).reason)
        assertEquals("No 1% drop",BatteryMath.drain(810000.0,0.0,true,40.0,false,3400.0).reason)
        assertEquals("Learning",BatteryMath.drain(0.0,0.0,true,0.0,true,3400.0).reason)
        assertEquals("Insufficient data",BatteryMath.drain(810000.0,0.0,false,40.0,false,3400.0).reason)
    }
    @Test fun recordedIntervalsAndPlugBoundaries(){
        val a=s(0,0,40,1500.0,-2.0,on=true)
        assertNull(BatteryMath.recordedDelta(a,s(180000,180000,39,1490.0,-2.0,on=true)))
        assertNull(BatteryMath.recordedDelta(a,s(30000,30000,40,1500.0,-2.0,on=true).copy(wall=120000)))
        val d=BatteryMath.recordedDelta(s(0,0,40,1500.0,-2.0),s(3600000,60000,39,1490.0,-2.0))!!
        assertEquals(3540000L,d.sleepMs)
        val boundary=BatteryMath.plugBoundary(a,s(30000,30000,41,1510.0,2.0,true,true))!!
        assertEquals(40,boundary.first.level)
        assertNull(boundary.second.usedPct);assertNull(boundary.second.dischargeMah);assertNull(boundary.second.energyWh)
        assertEquals(30000L,boundary.second.onMs)
    }
    @Test fun recoveryRequiresShortSameBootMatchingState(){
        val next=s(110000,100000,66,2000.0,-2.0)
        assertTrue(BatteryMath.canResume(5,5,100000,100000,66,false,next))
        assertFalse(BatteryMath.canResume(5,5,110000,110000,66,false,next))
        assertFalse(BatteryMath.canResume(5,4,100000,100000,66,false,next))
        assertFalse(BatteryMath.canResume(-1,-1,100000,100000,66,false,next))
        assertFalse(BatteryMath.canResume(5,5,100000,100000,65,false,next))
        assertFalse(BatteryMath.canResume(5,5,100000,100000,66,true,next))
        assertFalse(BatteryMath.canResume(5,5,100000,100000,66,false,next.copy(elapsed=300000,wall=300000)))
        assertFalse(BatteryMath.canResume(5,5,100000,100000,66,false,next.copy(wall=500000)))
        assertFalse(BatteryMath.canResume(5,5,100000,100000,null,false,next))
    }
    @Test fun interruptionReasons(){
        val a=s(0,0,70,2000.0,-2.0,on=true)
        assertEquals("Delayed interactive sample",BatteryMath.gapReason(a,s(130000,130000,69,1990.0,-2.0,on=true)))
        assertEquals("Screen transition not observed",BatteryMath.gapReason(a,s(30000,1000,69,1990.0,-2.0)))
        assertEquals("Wall clock changed",BatteryMath.gapReason(a,s(30000,30000,69,1990.0,-2.0).copy(wall=200000)))
    }
    @Test fun capacity(){
        assertNull(BatteryMath.capacity(null,80,1200.0,4800.0))
        assertEquals(6000.0,BatteryMath.capacity(20,80,1200.0,4800.0)!!,0.001)
        assertNull(BatteryMath.capacity(20,25,1200.0,1500.0))
        assertNull(BatteryMath.capacity(20,80,4800.0,1200.0))
        assertEquals(6000.0,BatteryMath.median(listOf(5900.0,6000.0,6200.0))!!,0.001)
    }
}
