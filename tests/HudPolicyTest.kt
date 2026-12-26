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
        val styled=old.copy(layout="stacked",secondary=HudStyle(true,listOf("gpuUsage","connection"),"pill",70,25,"#01A9FE"))
        assertEquals(styled,OverlaySettings.parse(styled.json()))
        assertEquals(34,HudPolicy.ids.size)
        assertEquals(listOf("fps","low"),HudPolicy.normalize(JSONArray(listOf("fps","fps","invalid","low")),HudPolicy.mainDefault))
        assertEquals(setOf("processor","memory","network"),HudPolicy.requiredGroups(setOf("cpuUsage","gpuUsage","ramUsed","connection","fps")))
    }
    @Test fun geometryDependsOnSelectionNotValueAndMissingRemainsMissing() {
        val selected=listOf("fps","average","cpuUsage","gpuUsage","ramUsed","fpsGraph")
        assertEquals(listOf(selected.take(4),listOf("ramUsed")),HudPolicy.rows(selected,"stacked"))
        assertEquals(listOf(selected.take(5)),HudPolicy.rows(selected,"pill"))
        val live=JSONObject().put("fps",9.0).put("frameTimes",JSONArray(listOf(11.0,15.0)))
        assertEquals("9",HudPolicy.value("fps",live,emptyMap(),0))
        assertEquals("15.0ms",HudPolicy.value("frameTime",live,emptyMap(),0))
        assertEquals("—",HudPolicy.value("gpuUsage",live,emptyMap(),0))
        val processor=JSONObject().put("values",JSONObject().put("cpuUsage",0)).put("fieldSampledAt",JSONObject().put("cpuUsage",1000L))
        assertEquals("0%",HudPolicy.value("cpuUsage",live,mapOf("processor" to processor),1100L))
        assertEquals("—",HudPolicy.value("cpuUsage",live,mapOf("processor" to processor),6000L))
        // Live-only values are independent of recording state.
        assertEquals("—",HudPolicy.value("fps",JSONObject(),emptyMap(),0))
    }
}
