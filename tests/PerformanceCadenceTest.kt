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
    @Test fun directDumpValidationAcceptsIdleButRejectsErrors(){
        assertTrue(PerformanceDumpPolicy.latency("8333333\n0 0 0\n"))
        assertTrue(PerformanceDumpPolicy.latency("8333333\n1 2 3\n"))
        assertFalse(PerformanceDumpPolicy.latency("Permission Denial: dump"))
        assertFalse(PerformanceDumpPolicy.latency("8333333\ninvalid"))
        assertTrue(PerformanceDumpPolicy.layerList("SurfaceView[game.example/.Main]"))
        assertFalse(PerformanceDumpPolicy.layerList("Permission denied: SurfaceFlinger"))
        assertFalse(PerformanceDumpPolicy.layerList(""))
        assertTrue(PerformanceDumpPolicy.foreground("ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)"))
        assertFalse(PerformanceDumpPolicy.foreground("Permission Denial: activity"))
    }
    @Test fun cadenceDoesNotChangeRecoveryOrFrameSampling(){
        assertEquals(5000L,PerformanceCadence.HISTORY_MS)
        assertEquals(1000L,PerformanceCadence.CHECKPOINT_MS)
        assertEquals(1000L,PerformanceCadence.OVERLAY_MS)
        assertEquals(5000L,PerformanceCadence.period("rxBytes"))
        assertEquals(750L,PerformanceCadence.initialOffset("storage"))
        assertEquals(1000L,PerformanceCadence.period("core0MHz"))
        assertEquals(173L,SamplingPolicy.delayMs("monitoring",430.5,20,false))
        assertTrue("hardware.batch" in DaemonWire.operations)
        assertFalse("exec" in DaemonWire.operations)
    }
}
