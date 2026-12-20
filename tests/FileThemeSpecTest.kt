package com.qtools.originos
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FileThemeSpecTest {
    private fun palette(light:Boolean,accent:String)=JSONObject().put("light",light)
        .put("bg",if(light)"#F6F6F7" else "#000000").put("surface","#141414").put("raised","#242424")
        .put("ink","#F5F5F5").put("muted","#A8A8AD").put("line","#373737").put("accent",accent)
        .put("onAccent","#101010").put("danger","#FF9BAF").put("good","#91E5C3").put("warning","#FFD28A")
    private fun packet(l:JSONObject,d:JSONObject)=JSONObject().put("light",l).put("dark",d).put("haptics",false).put("reduce",true)
    @Test fun acceptsAllAccentColoursWithoutOverridingPreferences(){
        for((light,dark) in listOf("#171717" to "#F5F5F5","#28627A" to "#ABE0F6","#00694F" to "#91E5C3","#6743A7" to "#C6AEFF","#885000" to "#FFD28A","#A32B54" to "#FF9CB7")){
            val a=FileThemeSpec.parse(packet(palette(true,light),palette(false,dark)).toString())
            assertEquals(light,a.resolve(true)["accent"]);assertEquals(dark,a.resolve(false)["accent"])
            assertFalse(a.haptics);assertTrue(a.reduce)
            val fixed=FileThemeSpec.parse(packet(palette(false,dark),palette(false,dark)).toString())
            assertEquals(fixed.resolve(false),fixed.resolve(true))
        }
    }
    @Test fun malformedPacketCannotSetArbitraryColours(){
        assertTrue(runCatching{FileThemeSpec.parse("{}")}.isFailure)
        assertTrue(runCatching{FileThemeSpec.parse(packet(palette(true,"red"),palette(false,"#FF9CB7")).toString())}.isFailure)
        assertEquals("#000000",FileThemeSpec.fallback().resolve(true)["bg"])
    }
}
