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
    private fun state(mah:Double,ms:Long?=null)=JSONObject().put("mah",mah).apply{if(ms!=null)put("ms",ms)}
    private fun breakdown(fg:Double,bg:Double,fgs:Double,cached:Double,ms:Long)=JSONObject().put("states",JSONObject()
        .put("fg",state(fg,ms)).put("bg",state(bg,ms)).put("fgs",state(fgs)).put("cached",state(cached)))
    @Test fun processStateDeltasPreserveResidual(){
        val a=breakdown(10.0,3.0,1.0,2.0,1000)
        val b=breakdown(16.0,5.0,2.0,3.0,61000)
        val d=SessionUsageMath.stateDelta(a,b,14.0,120000)
        assertEquals(6.0,d.getJSONObject("fg").getDouble("mah"),0.0)
        assertEquals(2.0,d.getJSONObject("bg").getDouble("mah"),0.0)
        assertEquals(60000L,d.getJSONObject("fg").getLong("ms"))
        assertEquals(4.0,d.getDouble("otherMah"),0.0)
        assertFalse(d.getJSONObject("fgs").has("ms"))
    }
    @Test fun missingAndRevisedStatesAreNotZero(){
        val a=breakdown(10.0,3.0,1.0,2.0,1000)
        val b=breakdown(9.0,5.0,2.0,3.0,500)
        b.getJSONObject("states").remove("cached")
        val d=SessionUsageMath.stateDelta(a,b,14.0,120000)
        assertFalse(d.has("fg"));assertFalse(d.has("cached"));assertFalse(d.has("otherMah"))
        assertEquals(2.0,d.getJSONObject("bg").getDouble("mah"),0.0)
        assertEquals(0,SessionUsageMath.stateDelta(JSONObject(),b,14.0,120000).length())
    }
    @Test fun inconsistentEnergyDoesNotHideValidTime(){
        val a=breakdown(10.0,3.0,1.0,2.0,1000)
        val b=breakdown(16.0,5.0,2.0,3.0,61000)
        val d=SessionUsageMath.stateDelta(a,b,4.0,120000)
        assertTrue(d.getBoolean("inconsistent"));assertFalse(d.has("otherMah"))
        assertFalse(d.getJSONObject("fg").has("mah"));assertEquals(60000L,d.getJSONObject("fg").getLong("ms"))
        assertFalse(d.has("fgs"))
    }
    @Test fun stateDurationCannotExceedAccountingInterval(){
        val a=breakdown(10.0,3.0,1.0,2.0,1000)
        val b=breakdown(16.0,5.0,2.0,3.0,900000)
        val d=SessionUsageMath.stateDelta(a,b,14.0,120000)
        assertFalse(d.getJSONObject("fg").has("ms"));assertEquals(6.0,d.getJSONObject("fg").getDouble("mah"),0.0)
    }
    @Test fun recoveredAndPartialAccounting(){
        val a=snap(2000,10000,mapOf("u0a1" to 1.0))
        val b=snap(903000,910000,mapOf("u0a1" to 2.0))
        val interrupted=session().put("gapCount",2)
        assertEquals("ready",SessionUsageMath.compare(a,b,interrupted,true).getString("status"))
        val late=snap(102000,110000,mapOf("u0a1" to 1.5))
        val partial=SessionUsageMath.compare(late,b,interrupted,true)
        assertEquals("ready",partial.getString("status"))
        assertFalse(partial.getBoolean("final"))
        assertEquals(102000L,partial.getLong("from"))
        assertFalse(SessionUsageMath.partialBaseline(late,session().put("startWall",103000)))
        val reset=b.put("provider","shizuku")
        val rejected=SessionUsageMath.compare(late,reset,interrupted,false)
        assertTrue(SessionUsageMath.shouldRebase(late,reset,interrupted,rejected))
        assertFalse(SessionUsageMath.shouldRebase(late,snap(103000,111000,mapOf("u0a1" to 2.0)),interrupted,rejected))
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
