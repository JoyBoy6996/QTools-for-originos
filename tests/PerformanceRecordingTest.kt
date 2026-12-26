package com.qtools.originos
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject

class PerformanceRecordingTest {
    @Test fun unavailableReasonsAreConfirmedAndNeverReplaceMeasurements(){
        val t=SessionTelemetry()
        t.begin("a",1000,JSONObject())
        val missing=JSONObject().put("values",JSONObject().put("batteryFullMah",JSONObject.NULL).put("cpuUsage",JSONObject.NULL))
            .put("status",JSONObject().put("batteryFullMah","Permission denied").put("cpuUsage","Waiting for samples"))
        t.sample("a",1100,missing)
        assertEquals(0,t.snapshot("a")!!.getJSONObject("unavailableMetrics").length())
        t.sample("a",1200,raw("cpuUsage" to 42.0))
        t.advance("a",200,true)
        val saved=t.snapshot("a")!!
        assertEquals("Permission denied",saved.getJSONObject("unavailableMetrics").getString("batteryFullMah"))
        assertFalse(saved.getJSONObject("unavailableMetrics").has("cpuUsage"))
        assertEquals(42.0,saved.getJSONObject("series").getJSONObject("cpuUsage").getDouble("avg"),0.001)
    }
    @Test fun cpuGraphHardwareCeilingIsSavedWithoutChangingSamples(){
        val t=SessionTelemetry()
        t.begin("cpu",1000,JSONObject())
        fun sample(max:Double)=JSONObject().put("values",JSONObject().put("cores",org.json.JSONArray().put(JSONObject().put("id",7).put("online",false).put("maxMHz",max))))
        t.sample("cpu",1000,sample(3210.0))
        t.sample("cpu",2000,sample(2400.0))
        val saved=t.snapshot("cpu")!!
        assertEquals(3210.0,saved.getJSONObject("metadata").getDouble("cpuMaxMHz"),0.001)
        assertFalse(saved.getJSONObject("series").has("core7MHz"))
    }
    @Test fun fullSessionDistributionPreservesEarlyStalls(){
        var now=1000000000L
        val r=RecordingEngine({now},{0L},capacity=8)
        val started=r.start("game.first",0)
        repeat(10000){i->
            val from=now;now+=if(i<100)100_000_000L else 10_000_000L
            r.accept(if(i<5000)"game.first" else "game.second",from,now)
        }
        val s=r.stop()!!
        assertEquals(started.id,s.id)
        assertEquals(10000L,s.statistics.count)
        assertEquals(10.0,s.statistics.low1!!,0.0001)
        assertEquals(10.0,s.low!!,0.0001)
        assertEquals(10.0,s.statistics.low01!!,0.0001)
        assertEquals(100L,s.statistics.over50)
        assertEquals(100.0,s.points.maxOf { it.peakMs },0.001)
        assertEquals(10.0,s.points.minOf { it.minMs },0.001)
        assertEquals(s.frames,s.points.sumOf { it.count })
        assertEquals(s.frames,s.statistics.ranges.sum())
        assertEquals(s.observedMs,s.statistics.rangeMs.sum(),0.001)
        assertEquals(s.frames,s.appStats.sumOf { it.frames })
        assertTrue(s.points.size<=8)
        assertEquals(s,r.snapshot())
    }
    private fun raw(vararg values:Pair<String,Any>)=JSONObject().put("values",JSONObject(values.toMap())).put("sources",JSONObject())
    @Test fun cutoffAndEnergyUseConfirmedTimeOnly(){
        val t=SessionTelemetry(4)
        t.begin("a",1000,JSONObject().put("device","fixture"))
        t.sample("a",999,raw("batteryPowerW" to -99.0))
        t.sample("a",1000,raw("batteryPowerW" to -4.0,"rxBytes" to 1000))
        t.sample("a",2000,raw("batteryPowerW" to -4.0,"rxBytes" to 1200))
        t.sample("a",3000,raw("batteryPowerW" to -4.0,"rxBytes" to 1300))
        t.sample("a",4000,raw("batteryPowerW" to -100.0))
        t.advance("a",2000,true)
        val s=t.snapshot("a")!!
        val power=s.getJSONObject("series").getJSONObject("batteryPowerW")
        assertEquals(3L,power.getLong("count"))
        assertEquals(-4.0,power.getDouble("min"),0.001)
        assertEquals(4.0*2/3600,s.getDouble("energyWh"),1e-9)
        assertEquals(4.0,s.getDouble("averageDischargeW"),1e-9)
        assertEquals(2000L,s.getLong("dischargeMs"))
        // Network is sampled at 2-second intervals, so the middle counter is intentionally skipped.
        assertEquals(300.0,s.getDouble("receivedBytes"),0.001)
        assertEquals("device",s.getString("networkScope"))
        assertEquals("unavailable",s.getString("appNetworkStatus"))
        assertEquals("trackedTarget",s.getString("appEventScope"))
        assertEquals(1L,s.getLong("discardedSamples"))
        assertNull(t.currentId())
        t.sample("a",4500,raw("batteryPowerW" to -999.0))
        t.begin("b",5000,JSONObject())
        t.sample("a",5500,raw("gpuFrequency" to 999.0))
        t.sample("b",5500,raw("gpuFrequency" to 500.0))
        t.advance("b",500,true)
        assertNull(t.snapshot("a"))
        assertEquals(500.0,t.snapshot("b")!!.getJSONObject("series").getJSONObject("gpuFrequency").getDouble("avg"),0.001)
    }
    @Test fun boundedTelemetryRetainsExtremaAndMissingDoesNotBecomeZero(){
        val t=SessionTelemetry(8)
        t.begin("a",1000,JSONObject())
        for(i in 0..3600){
            val at=1000+i*500L
            if(i!=15)t.sample("a",at,raw("gpuFrequency" to if(i==8)900.0 else 500.0))
            t.advance("a",at-1000,false)
        }
        t.advance("a",1800000,true)
        val s=t.snapshot("a")!!
        val g=s.getJSONObject("series").getJSONObject("gpuFrequency")
        assertEquals(3600L,g.getLong("count"))
        assertEquals(900.0,g.getDouble("max"),0.001)
        assertEquals(500.0,g.getDouble("min"),0.001)
        assertTrue(g.getJSONArray("points").length()<=8)
        assertTrue(s.getLong("bucketMs")>500)
        assertFalse(s.getJSONObject("series").has("gpuUsage"))
    }
    @Test fun releaseOnlyAfterTerminalSave(){
        val t=SessionTelemetry()
        t.begin("a",1000,JSONObject())
        t.sample("a",1000,raw("gpuFrequency" to 500.0))
        t.releaseSaved("a");assertNotNull(t.snapshot("a"))
        t.advance("a",1000,true)
        t.releaseSaved("other");assertNotNull(t.snapshot("a"))
        t.releaseSaved("a");assertNull(t.snapshot("a"))
        t.begin("b",2000,JSONObject())
        assertNotNull(t.snapshot("b"))
    }
    @Test fun chargeIntegrationAndMetadataUseReportedCurrent(){
        val t=SessionTelemetry()
        t.begin("charge",1000,JSONObject())
        for(i in 0..3){
            val at=1000L+i*1000
            t.sample("charge",at,raw("batteryMa" to -900.0,"batteryPowerW" to -4.0,"ramInstalledGB" to 8.0,"storageInstalledGB" to 256.0))
        }
        t.noteBatch("charge",25);t.noteBatch("charge",75)
        t.advance("charge",3000,true)
        val saved=t.snapshot("charge")!!
        assertEquals(0.75,saved.getDouble("consumedMah"),1e-9)
        assertEquals(3000L,saved.getLong("currentCoverageMs"))
        assertEquals(8.0,saved.getJSONObject("metadata").getDouble("ramInstalledGB"),0.001)
        assertEquals(50.0,saved.getJSONObject("samplingDiagnostics").getDouble("meanBatchMs"),0.001)
        assertTrue(saved.isNull("hourlyDrainPct"))
    }
    @Test fun gapsAndSignChangesAreNotIntegrated(){
        val t=SessionTelemetry()
        t.begin("a",1000,JSONObject())
        for((at,power) in listOf(1000L to -4.0,2000L to -4.0,3000L to 3.0,10000L to -4.0,11000L to -4.0)){
            t.sample("a",at,raw("batteryPowerW" to power))
            t.advance("a",at-1000,false)
        }
        t.advance("a",10000,true)
        val s=t.snapshot("a")!!
        assertEquals(8.0/3600,s.getDouble("energyWh"),1e-9)
        assertEquals(2000L,s.getLong("dischargeMs"))
    }
}
