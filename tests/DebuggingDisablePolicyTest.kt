package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class DebuggingDisablePolicyTest {
    @Test fun onlyAllowsFixedDisabledSettings(){
        assertEquals(listOf("development_settings_enabled"),DebuggingDisablePolicy.keys("developer"))
        assertEquals(listOf("adb_wifi_enabled"),DebuggingDisablePolicy.keys("wireless"))
        assertEquals(listOf("adb_wifi_enabled","development_settings_enabled"),DebuggingDisablePolicy.keys("both"))
        for(value in listOf("","enable","adb_enabled","global","both;id")){
            assertTrue(runCatching{DebuggingDisablePolicy.keys(value)}.isFailure)
        }
    }
    @Test fun independentlyVerifiesBothSettings(){
        assertTrue(DebuggingDisablePolicy.complete("developer",false,true))
        assertTrue(DebuggingDisablePolicy.complete("wireless",true,false))
        assertFalse(DebuggingDisablePolicy.complete("both",true,false))
        assertFalse(DebuggingDisablePolicy.complete("both",false,true))
        assertTrue(DebuggingDisablePolicy.complete("both",false,false))
    }
}
