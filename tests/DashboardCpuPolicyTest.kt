package com.qtools.originos
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class DashboardCpuPolicyTest{
    private fun sample(at:Long,value:Any?)=JSONObject().put("sampledAt",at).put("values",JSONObject().put("cpuUsage",value?:JSONObject.NULL))
    @Test fun missingOrInvalidSamplesAreNeverReusable(){
        assertNull(DashboardCpuPolicy.valid(null,1000))
        assertNull(DashboardCpuPolicy.valid(sample(1000,null),2000))
        assertNull(DashboardCpuPolicy.valid(sample(1000,101),2000))
        assertNull(DashboardCpuPolicy.valid(sample(1000,25),4001))
        assertNull(DashboardCpuPolicy.valid(sample(5000,25),4000))
    }
    @Test fun realZeroAndValidCpuAreReusable(){
        assertEquals(0.0,DashboardCpuPolicy.valid(sample(1000,0),2000)!!,0.001)
        assertEquals(42.5,DashboardCpuPolicy.valid(sample(1000,42.5),4000)!!,0.001)
    }
}
