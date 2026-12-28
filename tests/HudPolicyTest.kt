package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HudPolicyTest {
    @Test fun independentlyPersistBothOverlaysAndMigrateLegacy() {
        val old=OverlaySettings.parse("""{"enabled":true,"cpuUsage":false,"cpuTemperature":false,"gpuUsage":false,"gpuTemperature":false,"batteryPower":false,"batteryTemperature":false}""")
        assertEquals(listOf("fps"),old.metrics)
        assertFalse(old.secondary.enabled)
        val styled=old.copy(layout="stacked",secondary=HudStyle(true,listOf("gpuUsage","connection"),"stacked",70,25,"#01A9FE"))
        assertEquals(styled,OverlaySettings.parse(styled.json()))
        assertEquals(36,HudPolicy.ids.size)
        assertEquals(9,HudPolicy.mainIds.size)
        assertEquals(10,HudPolicy.secondaryMetrics(JSONArray(HudPolicy.ids.toList()),emptyList()).size)
        assertEquals(listOf("fps","cpuUsage","gpuUsage","ramPercent"),HudPolicy.mainMetrics(JSONArray(listOf("fps","cpuTemperature","gpuTemperature","ramUsed","connection")),emptyList()))
        assertEquals(listOf("fps","low"),HudPolicy.normalize(JSONArray(listOf("fps","fps","invalid","low")),HudPolicy.mainDefault))
        assertEquals(setOf("processor","memory","network"),HudPolicy.requiredGroups(setOf("cpuUsage","gpuUsage","ramUsed","connection","fps")))
    }
    @Test fun sensorNamesRequireFreshActualReading() {
        val sensors=JSONArray().put(JSONObject().put("name","ddr-therm").put("c",46.1).put("sampledAt",1000)).put(JSONObject().put("name","camera0").put("c",45.7).put("sampledAt",1000))
        val raw=mapOf("processor" to JSONObject().put("values",JSONObject().put("thermalSensors",sensors)))
        assertEquals("46.1°C",HudPolicy.value("ddrTemperature",JSONObject(),raw,1200,true))
        assertEquals("45.7°C",HudPolicy.value("sensor:camera0",JSONObject(),raw,1200,true))
        assertEquals("—",HudPolicy.value("ddrTemperature",JSONObject(),raw,6000,true))
    }
    @Test fun primaryPillGroupsBatteryAndRetainsSelection() {
        val selected=listOf("fps","cpuUsage","gpuUsage","batteryC","batteryPowerW")
        assertEquals(listOf(listOf("fps","cpuUsage","gpuUsage",HudPolicy.BATTERY_GROUP)),HudPolicy.rows(selected,"pill"))
        assertEquals(selected.map{listOf(it)},HudPolicy.rows(selected,"stacked",true))
        assertEquals(listOf("batteryC"),HudPolicy.mainDisplayIds(listOf("batteryC")))
        assertEquals(listOf("batteryPowerW"),HudPolicy.mainDisplayIds(listOf("batteryPowerW")))
        val battery=JSONObject().put("values",JSONObject().put("batteryC",38.3).put("batteryPowerW",-5.2))
            .put("fieldSampledAt",JSONObject().put("batteryC",1000L).put("batteryPowerW",1000L))
        assertEquals("38°C 5.2W",HudPolicy.mainValue(HudPolicy.BATTERY_GROUP,JSONObject(),mapOf("battery" to battery),1100L))
        assertEquals("— —",HudPolicy.mainValue(HudPolicy.BATTERY_GROUP,JSONObject(),mapOf("battery" to battery),9000L))
        assertEquals(100f,HudPolicy.mainSlot("cpuUsage",true),0.01f)
        assertEquals(74f,HudPolicy.mainSlot("cpuUsage",false),0.01f)
        assertEquals("pill",OverlaySettings.parse("{}").layout)
        assertEquals("stacked",OverlaySettings.parse("""{"layout":"stacked"}""").layout)
    }
    @Test fun compactMainGeometryFitsReferenceSelectionAndStaysStable() {
        val selected=listOf("fps","cpuUsage","gpuUsage","batteryC","batteryPowerW")
        val padding=HudPolicy.MAIN_PADDING_X*2-HudPolicy.MAIN_SEPARATOR
        val slot:(String)->Float={HudPolicy.mainSlot(it,true)}
        val rows=HudPolicy.rows(selected,"pill",false,450f-padding,slot)
        assertEquals(listOf(listOf("fps","cpuUsage","gpuUsage",HudPolicy.BATTERY_GROUP)),rows)
        val width=rows.single().sumOf{slot(it).toDouble()}.toFloat()+padding
        assertEquals(400f,width,0.01f)
        assertTrue(width<452f)
        assertEquals(32f,HudPolicy.MAIN_ROW_HEIGHT+HudPolicy.MAIN_PADDING_Y*2,0.01f)
        assertEquals("100% 180°C",HudPolicy.mainWidthSample("cpuUsage"))
        assertEquals("180°C -300.0W",HudPolicy.mainWidthSample(HudPolicy.BATTERY_GROUP))
        val narrow=HudPolicy.rows(selected,"pill",false,320f-padding,slot)
        assertEquals(rows.flatten(),narrow.flatten())
        assertTrue(narrow.all{row->row.sumOf{slot(it).toDouble()}+padding<=320.0})
        assertEquals(listOf(listOf("fps"),listOf("cpuUsage","gpuUsage"),listOf(HudPolicy.BATTERY_GROUP)),
            HudPolicy.rows(selected,"stacked",false,450f-padding,slot))
    }
    @Test fun capsuleAndCenteredRowsContainEveryMetric(){
        assertEquals(16f,HudPolicy.mainRadius(80f,32f,"pill",1,0),0.01f)
        assertEquals(18f,HudPolicy.mainRadius(220f,76f,"stacked",3,0),0.01f)
        assertEquals(18f,HudPolicy.mainRadius(100f,42f,"pill",0,1),0.01f)
        assertEquals(0f,HudPolicy.mainRowWidth(emptyList()){10f},0.01f)
        val ids=HudPolicy.mainIds.filterNot{it in HudPolicy.graphs}
        for(mask in 1 until (1 shl ids.size)){
            val selected=ids.filterIndexed{i,_->mask and (1 shl i)!=0}
            val expected=HudPolicy.mainDisplayIds(selected)
            for(labels in listOf(false,true))for(layout in listOf("pill","stacked"))for(width in listOf(160f,320f,450f,800f)){
                val slot:(String)->Float={HudPolicy.mainSlot(it,labels)}
                val rows=HudPolicy.rows(selected,layout,false,width-HudPolicy.MAIN_PADDING_X*2+HudPolicy.MAIN_SEPARATOR,slot)
                assertEquals(expected.sorted(),rows.flatten().sorted())
                assertTrue(rows.all{HudPolicy.mainRowWidth(it,slot)+HudPolicy.MAIN_PADDING_X*2<=width})
            }
        }
    }
    @Test fun hardwareRemainsFreshDuringFpsWarmupAndExpiresIndependently() {
        fun group(at:Long,vararg fields:Pair<String,Number>)=JSONObject()
            .put("sampledAt",at).put("values",JSONObject(fields.toMap()))
            .put("fieldSampledAt",JSONObject(fields.associate{it.first to at}))
        val hardware=mapOf(
            "processor" to group(1000L,"cpuUsage" to 48,"cpuTemperature" to 62,"gpuUsage" to 76,"gpuTemperature" to 64),
            "memory" to group(1000L,"ramUsed" to 4,"ramTotal" to 8,"swapUsed" to 1,"zramMemory" to 0.5,"memoryFrequency" to 2133),
            "battery" to group(1000L,"batteryC" to 38),
            "network" to group(1000L,"rxKBps" to 1000,"txKBps" to 0))
        val waiting=JSONObject()
        for(id in listOf("fps","average","low","low5","frameTime"))assertEquals("—",HudPolicy.value(id,waiting,hardware,2000L))
        assertEquals("48% 62°C",HudPolicy.mainValue("cpuUsage",waiting,hardware,2000L))
        assertEquals("76% 64°C",HudPolicy.mainValue("gpuUsage",waiting,hardware,2000L))
        assertEquals("50%",HudPolicy.value("ramPercent",waiting,hardware,2000L))
        assertEquals("0.5GB",HudPolicy.value("zramMemory",waiting,hardware,2000L))
        assertEquals("2133MHz",HudPolicy.value("memoryFrequency",waiting,hardware,6000L))
        assertEquals("1.00MB/s",HudPolicy.value("rxKBps",waiting,hardware,6000L))
        assertEquals("0.00MB/s",HudPolicy.value("txKBps",waiting,hardware,6000L))
        for(id in listOf("ramPercent","swapUsed","zramMemory","memoryFrequency","rxKBps","txKBps"))
            assertEquals("—",HudPolicy.value(id,waiting,hardware,6001L))
        assertEquals("38°C",HudPolicy.mainValue("batteryC",waiting,hardware,2000L))
        assertEquals("120",HudPolicy.mainValue("fps",JSONObject().put("fps",120),hardware,2000L))
    }
    @Test fun hardwareCacheRetainsOnlyRequestedGroupsAndNeverCrossesMonitorTokens(){
        fun sample(at:Long)=JSONObject().put("sampledAt",at)
        val old=OverlayRuntime.HardwareValues(1L,mapOf("processor" to sample(3000L),"memory" to sample(2000L)))
        val demand=OverlayRuntime.HardwareDemand(1L,setOf("processor","network"))
        assertEquals(setOf("processor"),OverlayRuntime.retainHardware(demand,old)!!.groups.keys)
        assertNull(OverlayRuntime.retainHardware(null,old))
        assertNull(OverlayRuntime.retainHardware(OverlayRuntime.HardwareDemand(2L,demand.groups),old))
        val partial=OverlayRuntime.HardwareValues(1L,mapOf("network" to sample(4000L),"processor" to sample(1000L),"memory" to sample(4000L)))
        val merged=OverlayRuntime.mergeHardware(demand,old,partial)!!
        assertEquals(setOf("processor","network"),merged.groups.keys)
        assertEquals(3000L,merged.groups.getValue("processor").getLong("sampledAt"))
        assertEquals(4000L,merged.groups.getValue("network").getLong("sampledAt"))
        assertEquals(merged,OverlayRuntime.mergeHardware(demand,merged,OverlayRuntime.HardwareValues(1L,emptyMap())))
        assertEquals(merged,OverlayRuntime.mergeHardware(demand,merged,OverlayRuntime.HardwareValues(2L,mapOf("processor" to sample(5000L)))))
    }
    @Test fun geometryDependsOnSelectionNotValueAndMissingRemainsMissing() {
        val selected=listOf("fps","average","cpuUsage","gpuUsage","ramPercent","fpsGraph")
        assertEquals(listOf(selected.take(2),selected.subList(2,4),listOf("ramPercent")),HudPolicy.rows(selected,"stacked"))
        assertEquals(listOf(selected.take(5)),HudPolicy.rows(selected,"pill"))
        assertEquals(selected.take(5).map{listOf(it)},HudPolicy.rows(selected,"stacked",true))
        assertEquals(listOf(selected.take(2),selected.subList(2,4),listOf("ramPercent")),HudPolicy.rows(selected,"pill",false,20f){10f})
        val live=JSONObject().put("fps",9.0).put("frameTimes",JSONArray(listOf(11.0,15.0)))
        assertEquals("9",HudPolicy.value("fps",live,emptyMap(),0))
        assertEquals("15.0ms",HudPolicy.value("frameTime",live,emptyMap(),0))
        assertEquals("—",HudPolicy.value("gpuUsage",live,emptyMap(),0))
        val processor=JSONObject().put("values",JSONObject().put("cpuUsage",0)).put("fieldSampledAt",JSONObject().put("cpuUsage",1000L))
        assertEquals("0% —",HudPolicy.mainValue("cpuUsage",live,mapOf("processor" to processor),1100L))
        assertEquals("0%",HudPolicy.value("cpuUsage",live,mapOf("processor" to processor),1100L))
        assertEquals("—",HudPolicy.value("cpuUsage",live,mapOf("processor" to processor),6000L))
        // Live-only values are independent of recording state.
        assertEquals("—",HudPolicy.value("fps",JSONObject(),emptyMap(),0))
    }
}
