package com.qtools.originos

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PerformanceCadenceTest {
    private fun raw(vararg fields:Pair<String,Any>)=JSONObject().put("values",JSONObject(mapOf(*fields)))
    @Test fun balancedCadencePreservesPowerAndNetworkIntegration(){
        val t=SessionTelemetry(recordingCadence=true)
        t.begin("id",1000,JSONObject())
        for(i in 0..5){
            val at=1000L+i*2000
            t.sample("id",at,raw("batteryPowerW" to -4.0))
            t.advance("id",at-1000,false)
        }
        t.sample("id",11000,raw("rxBytes" to 100L))
        t.sample("id",16000,raw("rxBytes" to 350L))
        t.advance("id",15000,true)
        val out=t.snapshot("id")!!
        assertEquals(10000L,out.getLong("dischargeMs"))
        assertEquals(4.0,out.getDouble("averageDischargeW"),0.00001)
        assertEquals(250.0,out.getDouble("receivedBytes"),0.00001)
        assertEquals(2000L,out.getJSONObject("series").getJSONObject("batteryPowerW").getLong("expectedMs"))
    }
    @Test fun missedSamplesDoNotBridgeLongGaps(){
        val t=SessionTelemetry(recordingCadence=true)
        t.begin("id",1000,JSONObject())
        t.sample("id",1000,raw("batteryPowerW" to -4.0,"rxBytes" to 100L))
        t.sample("id",21000,raw("batteryPowerW" to -4.0,"rxBytes" to 350L))
        t.advance("id",20000,true)
        val out=t.snapshot("id")!!
        assertEquals(0L,out.getLong("dischargeMs"))
        assertTrue(out.isNull("receivedBytes"))
    }
    @Test fun networkRateUsesActualElapsedTimeAndRejectsResetsAndLongGaps(){
        val old=Triple(1000L,2000L,1000L)
        val current=Triple(4000L,3500L,2500L)
        assertEquals(2.0 to 1.0,NetworkRatePolicy.rates(old,current,PerformanceCadence.NETWORK_MAX_GAP_MS))
        assertEquals(0.0 to 0.0,NetworkRatePolicy.rates(old,Triple(1000L,2000L,3000L),PerformanceCadence.NETWORK_MAX_GAP_MS))
        assertNull(NetworkRatePolicy.rates(null,current,5000L))
        assertNull(NetworkRatePolicy.rates(old,Triple(999L,3500L,3000L),5000L))
        assertNull(NetworkRatePolicy.rates(old,Triple(4000L,3500L,1000L),5000L))
        assertNull(NetworkRatePolicy.rates(old,Triple(4000L,3500L,6001L),5000L))
    }
    @Test fun memoryAndNetworkRetainTwoSecondSamplesWithoutDuplicatingCachedTimestamps(){
        val t=SessionTelemetry(recordingCadence=true)
        t.begin("id",1000L,JSONObject())
        val keys=listOf("ramUsed","ramAvailable","swapUsed","zramMemory","memoryFrequency","rxKBps","txKBps")
        for(i in 0..3){
            val at=1000L+i*2000L
            val fields:List<Pair<String,Any>> = keys.map{it to (i+1.0)}+listOf("rxBytes" to (1000L+i*2000L),"txBytes" to (2000L+i*1000L))
            val data=raw(*fields.toTypedArray())
            val times=JSONObject((keys+listOf("rxBytes","txBytes")).associateWith{at})
            data.put("fieldSampledAt",times)
            t.sample("id",at,data)
            t.sample("id",at+500L,data) // The same cached reading must not count twice.
            t.advance("id",at-1000L,false)
        }
        t.advance("id",6000L,true)
        val out=t.snapshot("id")!!
        for(key in keys){
            val track=out.getJSONObject("series").getJSONObject(key)
            assertEquals(key,2000L,track.getLong("expectedMs"))
            assertEquals(key,4L,track.getLong("count"))
            assertEquals(key,6000L,track.getLong("lastAt"))
        }
        assertEquals(6000.0,out.getDouble("receivedBytes"),0.0)
        assertEquals(3000.0,out.getDouble("sentBytes"),0.0)
    }
    @Test fun directDumpValidationAcceptsIdleButRejectsErrors(){
        assertTrue(PerformanceDumpPolicy.latency("8333333\n0 0 0\n"))
        assertTrue(PerformanceDumpPolicy.latency("8333333\n1 2 3\n"))
        assertFalse(PerformanceDumpPolicy.latency("Permission Denial: dump"))
        assertFalse(PerformanceDumpPolicy.latency("8333333\ninvalid"))
        assertFalse(PerformanceDumpPolicy.latency("8333333\n0 0 0\nPermission Denial: dump"))
        assertFalse(PerformanceDumpPolicy.layerList("Usage: dumpsys"))
        assertTrue(PerformanceDumpPolicy.layerList("SurfaceView[game.example/.Main]"))
        assertFalse(PerformanceDumpPolicy.layerList("Permission denied: SurfaceFlinger"))
        assertFalse(PerformanceDumpPolicy.layerList(""))
        assertTrue(PerformanceDumpPolicy.foreground("ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)"))
        assertFalse(PerformanceDumpPolicy.foreground("Permission Denial: activity"))
    }
    @Test fun cachedFieldsKeepTheirOriginalSampleTimes(){
        val t=SessionTelemetry(recordingCadence=true)
        t.begin("id",1000,JSONObject())
        val first=raw("cpuTemperature" to 75.0,"gpuFrequency" to 600.0)
            .put("fieldSampledAt",JSONObject().put("cpuTemperature",1000L).put("gpuFrequency",1500L))
        t.sample("id",2000,first)
        t.advance("id",1000,false)
        val second=raw("cpuTemperature" to 75.0,"gpuFrequency" to 700.0)
            .put("fieldSampledAt",JSONObject().put("cpuTemperature",1000L).put("gpuFrequency",2500L))
        t.sample("id",4000,second)
        t.advance("id",2000,true)
        val series=t.snapshot("id")!!.getJSONObject("series")
        assertEquals(1L,series.getJSONObject("cpuTemperature").getLong("count"))
        assertEquals(0L,series.getJSONObject("cpuTemperature").getLong("firstAt"))
        assertEquals(2L,series.getJSONObject("gpuFrequency").getLong("count"))
        assertEquals(1500L,series.getJSONObject("gpuFrequency").getLong("lastAt"))
    }
    @Test fun mergedFieldsKeepOriginalSourceTimes(){
        val values=JSONObject().put("cpuUsage",25).put("gpuFrequency",600)
        val times=JSONObject().put("cpuUsage",1000L)
        PerformanceSampleTimes.fillMissing(times,values,1500L)
        val before=PerformanceSampleTimes.presentKeys(values)
        values.put("gpuTemperature",71)
        val incoming=JSONObject().put("fieldSampledAt",JSONObject().put("gpuTemperature",1700L))
        assertTrue(PerformanceSampleTimes.mergeNew(times,before,values,incoming,2000L))
        assertEquals(1000L,times.getLong("cpuUsage"))
        assertEquals(1500L,times.getLong("gpuFrequency"))
        assertEquals(1700L,times.getLong("gpuTemperature"))
    }
    @Test fun cadenceDoesNotChangeRecoveryOrFrameSampling(){
        assertEquals(5000L,PerformanceCadence.HISTORY_MS)
        assertEquals(1000L,PerformanceCadence.CHECKPOINT_MS)
        assertEquals(1000L,PerformanceCadence.OVERLAY_MS)
        assertTrue(PerformanceCadence.FOREGROUND_MS+PerformanceCadence.FOREGROUND_DUMP_MS<2500L)
        assertEquals(2000L,PerformanceCadence.period("rxBytes"))
        assertEquals(2000L,PerformanceCadence.groups.getValue("memory"))
        assertEquals(2000L,PerformanceCadence.groups.getValue("network"))
        assertEquals(5000L,PerformanceCadence.groups.getValue("storage"))
        for(key in listOf("ramUsed","ramAvailable","swapUsed","zramMemory","memoryFrequency","rxKBps","txKBps","rxBytes","txBytes"))assertEquals(2000L,PerformanceCadence.period(key))
        assertEquals(750L,PerformanceCadence.initialOffset("storage"))
        assertEquals(1000L,PerformanceCadence.period("core0MHz"))
        assertEquals(5000L,PerformanceCadence.period("diskReadMiBs"))
        assertEquals(5000L,PerformanceCadence.period("diskWriteMiBs"))
        assertEquals(173L,SamplingPolicy.delayMs("monitoring",430.5,20,false))
        assertTrue("hardware.batch" in DaemonWire.operations)
        assertFalse("exec" in DaemonWire.operations)
    }
}
