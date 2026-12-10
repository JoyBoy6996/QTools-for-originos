package com.qtools.originos
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*

class BatterySessionUsageTest{
    private fun snap(at:Long,ms:Long,values:Map<String,Double>):JSONObject{
        val rows=JSONArray()
        for((uid,mah) in values)rows.put(JSONObject().put("uid",uid).put("mah",mah))
        return JSONObject().put("available",true).put("complete",true).put("omitted",0).put("rows",rows)
            .put("readStartedAt",at-1000).put("readAt",at).put("readStartedElapsed",at-1000).put("readElapsed",at)
            .put("provider","domain").put("summary",JSONObject().put("startClock","2026-01-01-00-00-00").put("systemStarts",0).put("onBattery",true).put("batteryMs",ms).put("accountingCapacityMah",3331))
    }
    private fun session()=JSONObject().put("startWall",1000).put("endWall",902000)
    @Test fun matchedPositiveOnly(){
        val a=snap(2000,10000,mapOf("u0a1" to 120.0,"u0a2" to 30.9,"1000" to 156.0,"u0a3" to 1.0))
        val b=snap(903000,910000,mapOf("u0a1" to 136.0,"u0a2" to 30.7,"1000" to 165.0,"u0a4" to 10.0))
        val r=SessionUsageMath.compare(a,b,session(),true)
        assertEquals("ready",r.getString("status"));assertEquals(1,r.getInt("revised"));assertEquals(2,r.getInt("unmatched"))
        assertEquals(25.0,r.getDouble("total"),0.0)
        assertEquals(64.0,r.getJSONArray("rows").getJSONObject(0).getDouble("share"),0.0)
    }
    @Test fun identityChangeAndProviderSwitch(){
        val a=snap(2000,10000,mapOf("u0a1" to 1.0,"1000" to 3.0))
        val b=snap(903000,910000,mapOf("u0a1" to 4.0,"1000" to 5.0))
        a.getJSONArray("rows").getJSONObject(0).put("identity","old")
        b.getJSONArray("rows").getJSONObject(0).put("identity","new")
        val result=SessionUsageMath.compare(a,b,session(),true)
        assertEquals(1,result.getInt("unmatched"));assertEquals(2.0,result.getDouble("total"),0.0)
        assertEquals("unavailable",SessionUsageMath.compare(a,b.put("provider","shizuku"),session(),true).getString("status"))
    }
    @Test fun invalidEpochAndTiming(){
        val a=snap(2000,10000,mapOf("u0a1" to 1.0))
        val b=snap(903000,910000,mapOf("u0a1" to 2.0))
        assertEquals("unavailable",SessionUsageMath.compare(a,b.put("complete",false),session(),true).getString("status"))
        b.put("complete",true).getJSONObject("summary").put("startClock","2026-01-02-00-00-00")
        assertEquals("unavailable",SessionUsageMath.compare(a,b,session(),true).getString("status"))
        b.getJSONObject("summary").put("startClock","2026-01-01-00-00-00")
        assertEquals("unavailable",SessionUsageMath.compare(a,b,session().put("endWall",800000),true).getString("status"))
    }
}
