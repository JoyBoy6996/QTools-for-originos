package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class CpuAppsPolicyTest {
    private val raw="""CPU usage from 6000ms to 1000ms ago (now):
  80% 10/com.example.app: 60% user + 20% kernel
  40.0% 11/com.example.app:worker: 40% user
  120% 12/com.other: 90% user + 30% kernel
  - 50% 13/com.gone: 50% user
  5% 14/system_server: 5% user
  20% 15/unknown: 20% user
  22% TOTAL: 15% user + 7% kernel"""
    @Test fun parseAndGroup(){
        val sample=CpuAppsPolicy.parse(raw)
        assertEquals(5000L,sample.intervalMs);assertEquals(1000L,sample.ageMs)
        assertEquals(5,sample.processes.size)
        val ps=listOf(RamProcessParser.Row(10,10001,"com.example.app",null),RamProcessParser.Row(11,10001,"com.example.app:worker",null),
            RamProcessParser.Row(12,10002,"com.other",null),RamProcessParser.Row(14,1000,"system_server",null),RamProcessParser.Row(15,10003,"unknown",null))
        val apps=listOf(CpuAppsPolicy.App("com.example.app",10001),CpuAppsPolicy.App("com.other",10002),CpuAppsPolicy.App("a",10003),CpuAppsPolicy.App("b",10003))
        val result=CpuAppsPolicy.aggregate(sample,ps,apps,8)
        assertEquals(listOf("com.example.app","com.other"),result.map{it.pkg})
        assertEquals(15.0,result[0].percent,0.001);assertEquals(15.0,result[1].percent,0.001)
        assertTrue(CpuAppsPolicy.aggregate(sample,listOf(RamProcessParser.Row(10,10001,"different",null)),apps,8).isEmpty())
    }
    @Test fun alternateAndroidTimestamps(){
        val later=CpuAppsPolicy.parse(raw.replace("6000ms to 1000ms ago","0ms to 5000ms later"))
        assertEquals(5000L,later.intervalMs);assertEquals(0L,later.ageMs)
        val crossing=CpuAppsPolicy.parse(raw.replace("6000ms to 1000ms ago","4000ms to -1000ms ago"))
        assertEquals(5000L,crossing.intervalMs);assertEquals(0L,crossing.ageMs)
    }
    @Test fun historicalFallbackIsExplicitAndBounded(){
        val sample=CpuAppsPolicy.parse(raw.replace("6000ms to 1000ms","210000ms to 20000ms"),allowHistorical=true)
        assertEquals(190000L,sample.intervalMs);assertEquals(20000L,sample.ageMs)
        try{CpuAppsPolicy.parse(raw.replace("6000ms to 1000ms","400000ms to 310000ms"),allowHistorical=true);fail("too old")}catch(_:IllegalStateException){}
    }
    @Test fun staleOrIncompleteRejected(){
        for(input in listOf(raw.replace("6000ms to 1000ms","22000ms to 17000ms"),raw.substringBefore("  22% TOTAL"),"Permission Denial")){
            try{CpuAppsPolicy.parse(input);fail("expected invalid CPU output")}catch(_:IllegalStateException){}
        }
    }
}
