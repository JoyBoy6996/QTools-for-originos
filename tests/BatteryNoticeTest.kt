package com.qtools.originos
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BatteryNoticeTest{
    @Test fun dischargeAndSleep(){
        val raw=JSONObject().put("batteryPercent",38).put("batteryC",36.9).put("batteryMa",-250).put("batteryPowerW",-.95).put("plugged",0).put("batteryStatus","Discharging")
        val s=JSONObject().put("plugged",0).put("onMs",3600000).put("offMs",3600000).put("sleepMs",2700000).put("pctCoverageMs",7200000).put("onPct",8).put("offPct",2)
        val text=BatteryNotice.describe(raw,s)
        assertEquals("38% · 36.9°C · Discharging",text.title)
        assertTrue(text.body.contains("75%"));assertTrue(text.body.contains("Active drain: 8.00%/h"));assertTrue(text.body.contains("Idle drain: 2.00%/h"))
        assertTrue(BatteryNotice.describe(raw,s.put("pctCoverageMs",0)).body.contains("Active drain: Insufficient data"))
        assertFalse(BatteryNotice.describe(raw,s.put("plugged",1)).body.contains("Screen on"))
    }
    @Test fun shortIntervalsAndCoverage(){
        val raw=JSONObject().put("plugged",0).put("batteryPercent",21)
        val session=JSONObject().put("plugged",0).put("onMs",14000).put("offMs",6000).put("sleepMs",2000).put("onPct",0).put("offPct",0).put("pctCoverageMs",20000)
        val text=BatteryNotice.describe(raw,session)
        assertTrue(text.body.contains("Screen on: 14s (0%)"))
        assertTrue(text.body.contains("Screen off: 6s (0%)"))
        assertTrue(text.body.contains("Active drain: Learning"));assertTrue(text.body.contains("Idle drain: Learning"))
        assertTrue(text.body.contains("Awake: 4s"))
        assertFalse(BatteryNotice.describe(raw,session.put("pctCoverageMs",0)).body.contains("Screen on: 14s (0%)"))
    }
    @Test fun flatLevelIsNotZeroDrain(){
        val raw=JSONObject().put("plugged",0).put("batteryPercent",40)
        val s=JSONObject().put("plugged",0).put("onMs",810000).put("offMs",0).put("onPct",0).put("offPct",0).put("pctCoverageMs",810000).put("onChargeMah",40).put("onChargeMs",810000)
        assertTrue(BatteryNotice.describe(raw,s).body.contains("Active drain: No 1% drop"))
        val refined=BatteryNotice.describe(raw,s,reference=3400.0).body
        assertTrue(refined.contains("Active drain: ~5.23%/h"))
        assertTrue(refined.contains("Idle drain: Learning"))
        assertFalse(refined.contains("Awake: 0s (100%)"))
    }
    @Test fun noInventedReadings(){
        val text=BatteryNotice.describe(JSONObject(),null)
        assertEquals("Battery monitoring",text.title);assertFalse(text.body.contains("0%"))
        assertEquals(50,BatteryNotice.RETENTION_DAYS)
    }
    @Test fun gapsDoNotInflateMeasuredDrain(){
        val s=JSONObject().put("plugged",0).put("state","active").put("onMs",3600000).put("offMs",3600000)
            .put("sleepMs",2700000).put("pctCoverageMs",7200000).put("onPct",8).put("offPct",2)
            .put("startPct",100).put("endPct",85).put("gapCount",1).put("gapMs",120000)
        val body=BatteryNotice.sessionSummary(s)
        assertTrue(body.contains("Active drain: 8.00%/h"))
        assertTrue(body.contains("Idle drain: 2.00%/h"))
        assertTrue(body.contains("Recorded duration: 2h 0m"))
        assertFalse(body.contains("Current QTools session"))
        assertTrue(body.contains("Tracking gaps: 1"))
        assertTrue(body.contains("Unrecorded time: 2m 0s"))
    }
    @Test fun historicalSummaryUsesSameRates(){
        val s=JSONObject().put("plugged",0).put("state","completed").put("onMs",3600000).put("offMs",3600000).put("sleepMs",2700000).put("pctCoverageMs",7200000).put("onPct",8).put("offPct",2)
        val body=BatteryNotice.sessionSummary(s)
        assertTrue(body.contains("Active drain: 8.00%/h"))
        assertTrue(body.contains("Idle drain: 2.00%/h"))
        assertFalse(body.contains("Current QTools session"))
    }
    @Test fun unknownPlugStateNeverInventsSession(){
        val s=JSONObject().put("plugged",0).put("onMs",1000).put("offMs",0)
        assertFalse(BatteryNotice.describe(JSONObject(),s).body.contains("Screen on"))
    }
    @Test fun charging(){
        val text=BatteryNotice.describe(JSONObject().put("plugged",1).put("batteryStatus","Charging"),JSONObject().put("plugged",1).put("startPct",38).put("endPct",80).put("onMs",600000).put("offMs",900000))
        assertTrue(text.body.contains("Charged: +42%"));assertFalse(text.body.contains("Estimated time to full"));assertTrue(text.body.contains("25m"));assertFalse(text.body.contains("Screen on"))
    }
}
