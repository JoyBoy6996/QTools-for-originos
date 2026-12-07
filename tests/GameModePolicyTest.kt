package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class GameModePolicyTest{
    private val help="list-modes <PACKAGE>\n list-configs <PACKAGE>\n mode [standard|custom] <PACKAGE>\n set [configs] <PACKAGE>\n --fps: Integer value. 0 to disable.\n --downscale [0.3|disable]\n reset <PACKAGE>"
    @Test fun detectsModernAndLegacyDisable(){
        val c=GameModePolicy.capabilities(help)
        assertTrue(c.read&&c.mode&&c.custom&&c.reset);assertEquals("0",c.fpsOff)
        assertEquals("disable",GameModePolicy.capabilities(help.replace("--fps: Integer value. 0 to disable.","--fps [30|60|disable]")).fpsOff)
        assertEquals("",GameModePolicy.capabilities(help.replace("0 to disable.","integer")).fpsOff)
    }
    @Test fun modeReadback(){
        val p=GameModePolicy.parseModes("com.example.game current mode: performance, available game modes: [standard,performance,custom]")
        assertEquals("performance",p.current);assertEquals(listOf("standard","performance","custom"),p.available)
        assertNull(GameModePolicy.parseModes("unrecognized output").current)
    }
    @Test fun actualHelpAndConfig(){
        val raw="Game manager (game) commands:\n downscale\n Deprecated. Please use custom command.\n"+help
        assertTrue(GameModePolicy.validHelp(raw))
        assertEquals("set",GameModePolicy.capabilities(raw).customCommand)
        assertEquals("custom",GameModePolicy.capabilities(raw.replace("set [configs]","custom [configs]")).customCommand)
        assertFalse(GameModePolicy.validHelp("Permission denied"))
        assertTrue(GameModePolicy.customMatches("Modes: {4=[Game Mode:4,Scaling:0.8,Use Angle:false,Fps:60]}",60,80))
        assertTrue(GameModePolicy.customMatches("[Game Mode:4,Scaling:-1.0,Fps:]",0,100))
        assertFalse(GameModePolicy.customMatches("[Game Mode:2,Scaling:0.8,Fps:60]",60,80))
        assertFalse(GameModePolicy.customMatches("[Game Mode:4,Scaling:0.7,Fps:60]",60,80))
        assertTrue(GameModePolicy.neutralOrAbsentCustom("No interventions found for com.example.game"))
        assertFalse(GameModePolicy.neutralOrAbsentCustom("Modes: {4=[Game Mode:4,unexpected config]}"))
    }
    @Test fun structuredArgs(){
        assertEquals(listOf("set","--user","0","--fps","0","--downscale","disable","com.example.game"),GameModePolicy.customArgs("com.example.game",0,100,0,"0"))
        assertEquals("0.8",GameModePolicy.customArgs("com.example.game",60,80,0,"disable")[6])
        assertFalse(GameModePolicy.validPackage("com.example; reboot"))
        try{GameModePolicy.customArgs("com.example.game",144,95,0,"0");fail("Expected validation")}catch(_:IllegalArgumentException){}
    }
}
