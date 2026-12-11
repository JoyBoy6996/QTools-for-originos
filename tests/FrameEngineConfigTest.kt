package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class FrameEngineConfigTest{
    private val profile=FrameEnginePolicy.Profile("com.example.video",true,true,FrameEnginePolicy.Ratio(30,120))
    @Test fun persistedConfigurationRoundTrip(){
        val config=FrameEngineConfig(true,true,FrameEnginePolicy.Thermal(false,440,400),listOf(profile))
        assertEquals(config,FrameEngineConfig.parse(config.json().toString()))
    }
    @Test fun duplicateProfilesRejected(){
        val config=FrameEngineConfig(profiles=listOf(profile,profile))
        assertTrue(runCatching{FrameEngineConfig.parse(config.json().toString())}.isFailure)
    }
    @Test fun nativeModeNotAllowedForArbitraryApps(){
        val config=FrameEngineConfig(profiles=listOf(profile.copy(backend=FrameEnginePolicy.Backend.NATIVE_106)))
        assertTrue(runCatching{FrameEngineConfig.parse(config.json().toString())}.isFailure)
    }
    @Test fun invalidThresholdsRejected(){
        val raw=FrameEngineConfig().json().put("hot",450).put("cool",450)
        assertTrue(runCatching{FrameEngineConfig.parse(raw.toString())}.isFailure)
    }
}
