package com.qtools.originos
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FrameEngineEditTest {
    private fun edit(c:FrameEngineConfig,raw:String)=FrameEngineEdit.apply(c,JSONObject(raw))
    @Test fun removingLastProfileLeavesMasterEnabled(){
        val start=FrameEngineConfig(enabled=true)
        val added=edit(start,"""{"op":"add","pkg":"game.test"}""")
        val removed=edit(added,"""{"op":"remove","pkg":"game.test"}""")
        assertTrue(removed.enabled);assertTrue(removed.profiles.isEmpty())
    }
    @Test fun independentTogglesPreserveOtherProfiles(){
        var c=edit(FrameEngineConfig(enabled=true),"""{"op":"add","pkg":"game.first"}""")
        c=edit(c,"""{"op":"add","pkg":"game.second"}""")
        c=edit(c,"""{"op":"fi","pkg":"game.first","value":false}""")
        c=edit(c,"""{"op":"sr","pkg":"game.first","value":true}""")
        assertTrue(c.enabled);assertFalse(c.profiles[0].fg);assertTrue(c.profiles[0].sr)
        assertTrue(c.profiles[1].fg);assertFalse(c.profiles[1].sr)
    }
    @Test fun nativePresetChosenOnlyForObservedPackage(){
        var c=edit(FrameEngineConfig(),"""{"op":"add","pkg":"com.pubg.imobile"}""")
        c=edit(c,"""{"op":"preset","pkg":"com.pubg.imobile","source":72,"target":144}""")
        assertEquals(FrameEnginePolicy.Backend.NATIVE_106,c.profiles.single().backend)
        c=edit(c,"""{"op":"preset","pkg":"com.pubg.imobile","source":60,"target":120}""")
        assertEquals(FrameEnginePolicy.Backend.SOLCUBE,c.profiles.single().backend)
    }
    @Test fun thermalThresholdAndInvalidEdits(){
        val c=edit(FrameEngineConfig(),"""{"op":"hot","value":400}""")
        assertEquals(400,c.thermal.hot);assertEquals(390,c.thermal.cool)
        assertTrue(runCatching{edit(c,"""{"op":"cool","value":410}""")}.isFailure)
        assertTrue(runCatching{edit(c,"""{"op":"fi","pkg":"game.none","value":true}""")}.isFailure)
    }
}
