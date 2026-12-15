package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class HourlyDrainTest {
    @Test fun rateUsesCurrentAndCapacity(){
        assertEquals(18.0,HourlyDrain.rate(-900.0,5000.0,"Discharging")!!,0.0001)
        assertEquals(-20.0,HourlyDrain.rate(1000.0,5000.0,"Charging")!!,0.0001)
        assertNull(HourlyDrain.rate(-900.0,null,"Discharging"))
        assertNull(HourlyDrain.rate(-900.0,0.0,"Discharging"))
        assertNull(HourlyDrain.rate(-900.0,5000.0,"Charging"))
        assertNull(HourlyDrain.rate(900.0,5000.0,"Discharging"))
    }
    @Test fun timeWeightedCoverageAndGaps(){
        val drain=HourlyDrain()
        drain.add(0,10.0,5000)
        drain.add(2000,20.0,5000)
        drain.add(5000,30.0,5000)
        assertEquals(21.0,drain.estimate(6000)!!,0.0001)
        assertNull(drain.estimate(7000))
        drain.add(15000,10.0,5000)
        assertEquals(5000L,drain.coveredMs)
        assertNull(drain.estimate(15000))
        drain.add(16000,-5.0,5000)
        assertNull(drain.estimate(6000))
        drain.reset()
        assertNull(drain.estimate(1000))
        drain.add(0,0.0,5000);drain.add(1000,0.0,5000)
        assertEquals(0.0,drain.estimate(1000)!!,0.0001)
    }
    @Test fun sessionWatermarkAndReset(){
        val t=SessionTelemetry()
        t.begin("one",1000,org.json.JSONObject())
        fun sample(at:Long,rate:Double)=t.sample("one",1000+at,org.json.JSONObject().put("values",org.json.JSONObject().put("batteryDrainRatePctH",rate)))
        sample(0,18.0);sample(1000,18.0);sample(2000,18.0)
        t.advance("one",2000,true)
        val result=t.snapshot("one")!!
        assertEquals(18.0,result.getDouble("hourlyDrainPct"),0.0001)
        assertEquals(2000L,result.getLong("hourlyDrainCoverageMs"))
        assertFalse(result.getJSONObject("series").has("batteryDrainRatePctH"))
        t.releaseSaved("one");t.begin("two",5000,org.json.JSONObject())
        assertTrue(t.snapshot("two")!!.isNull("hourlyDrainPct"))
    }
}
