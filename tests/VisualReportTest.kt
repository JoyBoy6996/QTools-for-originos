package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class VisualReportTest {
    private fun track(avg:Double,min:Double=avg,max:Double=avg)=JSONObject().put("avg",avg).put("min",min).put("max",max)
        .put("points",JSONArray().put(JSONArray(listOf(0,avg,min,max,1,100,100))))
        .put("expectedMs",1000)
    private fun legacy()=JSONObject().put("packageName","game.test").put("recordingElapsedMs",10000).put("bucketMs",1000)
        .put("average",119.2).put("maximum",121).put("minimum",108).put("minimumKind","interval")
        .put("points",JSONArray().put(JSONObject().put("ms",500).put("fps",120).put("count",120).put("peakMs",66).put("minMs",8)))
    @Test fun legacyAndMissingSensors(){
        val d=VisualReport.Data(legacy())
        assertEquals(8,d.metrics().size)
        assertEquals("119.2",d.metrics()[2].value)
        assertEquals("-",d.metrics()[7].value)
        assertEquals(2,d.primary().size)
        assertTrue(d.primary().first().footer!!.contains("valid samples linked"))
        assertEquals(66.0,d.primary()[1].series[0].points[0].max,0.001)
        assertTrue(d.primary()[1].spikes)
        assertTrue(d.warnings().isEmpty())
    }
    @Test fun chartOrderClustersAndPower(){
        val item=legacy()
        val tracks=JSONObject().put("cpuUsage",track(54.0)).put("core0Usage",track(20.0)).put("core1Usage",track(30.0))
            .put("core0MHz",track(1000.0)).put("core1MHz",track(1200.0)).put("batteryC",track(31.0))
            .put("cpuTemperature",track(78.9,64.2,104.2).put("above90Ms",22000))
            .put("batteryPowerW",track(-3.74,-7.86,2.0)).put("batteryPercent",track(65.0)).put("gpuUsage",track(89.0))
        item.put("frameStatistics",JSONObject().put("low5",115.5).put("jitter",1.1))
        item.put("telemetry",JSONObject().put("bucketMs",500).put("averageDischargeW",3.74).put("series",tracks)
            .put("clusters",JSONObject().put("0","policy0").put("1","policy0")))
        val d=VisualReport.Data(item);val charts=d.primary()
        assertEquals(6,charts.size)
        assertEquals(listOf("FPS & temperature","Frame time (bucket intervals)","CPU usage","CPU frequency","Power & battery capacity","CPU temperature"),charts.map{it.title})
        assertEquals(listOf("FPS","°C"),charts[0].series.map{it.unit})
        assertEquals(charts[2].series[1].color,charts[3].series[0].color)
        assertEquals(1100.0,charts[3].series[0].points[0].avg,0.001)
        val p=charts[4].series[0].points[0]
        assertEquals(3.74,p.avg,0.001);assertEquals(7.86,p.max,0.001);assertEquals(-2.0,p.min,0.001)
        assertEquals(-3.74,tracks.getJSONObject("batteryPowerW").getDouble("avg"),0.001)
        assertTrue(d.warnings().first().contains("104.2"))
        assertEquals("3.74",d.metrics()[7].value)
        assertTrue(d.additional().any{it.title=="GPU utilization"})
    }
    @Test fun detailedExportsUseSampledStatisticsAndPreserveMissingWindows(){
        val item=legacy().put("detailVersion",1).put("detailThrough",10).put("detailStoredThrough",10)
            .put("detailLimitMs",7200000).put("sampleStatistics",JSONObject().put("minimum",30).put("maximum",120).put("jitter",18))
            .put("fpsDetail",JSONArray().put(JSONArray(listOf(0,120,1000,8,16,0,1000,1000,0,true)))
                .put(JSONArray(listOf(1,4,100,8,50,1000,1100,100,0,false)))
                .put(JSONArray(listOf(2,30,1000,8,300,2000,3000,1000,1,true))))
        val d=VisualReport.Data(item)
        assertEquals(listOf(120.0,30.0),d.fps(false)!!.points.map{it.avg})
        assertEquals(3,d.fps(true)!!.points.size)
        assertEquals(300.0,d.fps(true)!!.points.last().max,0.001)
        assertEquals("30.0",d.metrics()[1].value)
        assertEquals("18.0",d.metrics()[3].value)
        item.put("detailStoredThrough",1)
        assertEquals(1,VisualReport.Data(item).fps(false)!!.points.size)
    }
    @Test fun fineDetailExportsUseCorrectTimeAndPeak(){
        val item=legacy().put("detailVersion",2).put("detailThrough",40).put("detailStoredThrough",40).put("detailLimitMs",7200000)
            .put("fpsDetail",JSONArray().put(JSONArray(listOf(0,15,250,16,17,0,250,250,0,true)))
                .put(JSONArray(listOf(1,5,250,16,100,250,500,250,0,true)))
                .put(JSONArray(listOf(3,15,250,16,17,750,1000,250,1,true))))
        val points=ReportFpsTimeline.points(item)
        assertEquals(listOf(0L,250L,750L),points.map{it.start})
        assertEquals(500L,points[1].end)
        assertEquals(20.0,points[1].fps,0.001)
        assertEquals(100.0,points[1].peakMs,0.001)
        assertTrue(ReportFpsTimeline.resolution(item).contains("250ms"))
        assertEquals(100.0,VisualReport.Data(item).fps(true)!!.points[1].max,0.001)
        item.put("detailStoredThrough",2)
        assertFalse(ReportFpsTimeline.detailed(item))
        assertEquals(1,ReportFpsTimeline.points(item).size)
    }
    @Test fun redesignedSummaryMatchesRecordedData(){
        val item=legacy().put("average",116.1).put("observedMs",9500)
            .put("sampleStatistics",JSONObject().put("minimum",55.1).put("maximum",120.3).put("jitter",6.7))
            .put("frameStatistics",JSONObject().put("low5",69.6))
            .put("points",JSONArray().put(JSONObject().put("ms",500).put("fps",15)))
            .put("telemetry",JSONObject().put("averageDischargeW",2.6).put("series",JSONObject()
                .put("cpuTemperature",track(62.2,50.0,78.0)).put("batteryC",track(38.7,35.0,40.0))))
        val s=VisualReport.Data(item).summary()
        assertEquals("Near 120 FPS",s.title)
        assertEquals("Lowest plotted FPS: 15.0. CPU peaked at 78.0°C.",s.description)
        assertTrue(s.lowWarning)
        assertEquals("55.1",s.performance[1].value)
        assertEquals("38.7",s.thermal[1].value)
        assertEquals("2.60",s.thermal[2].value)
        assertEquals("FPS unavailable",VisualReport.Data(JSONObject()).summary().title)
        assertTrue(VisualReport.Data(item.put("observedMs",10)).summary().description.contains("Limited FPS coverage"))
    }
    @Test fun paginationKeepsEveryBlockAndBounds(){
        val h=listOf(84f,51f,106f,208f,208f,208f,208f,208f,208f,390f,67f)
        val pages=VisualReport.paginate(h)
        assertEquals(h.indices.toList(),pages.flatten())
        assertTrue(pages.size>1)
        for((i,page) in pages.withIndex()){
            val top=if(i==0)14f else 42f
            val occupied=top+page.sumOf{(h[it]+6).toDouble()}-6
            assertTrue(occupied<=842f*600f/595f-31)
        }
        val ticks=VisualReport.ticks(-2.0,7.86)
        assertTrue(ticks.first()<=-2&&ticks.last()>=7.86)
        assertTrue(ticks.zipWithNext().all{it.first<it.second})
    }
}
