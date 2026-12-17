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

    @Test fun exactCommandsRunThroughCleanShell(){
        val wireless=DebuggingDisablePolicy.command("adb_wifi_enabled",true)
        val developer=DebuggingDisablePolicy.command("development_settings_enabled",true)
        assertEquals(listOf("/system/bin/sh","-c"),wireless.take(2))
        assertTrue(wireless.last().endsWith("/system/bin/settings put global adb_wifi_enabled 0"))
        assertTrue(developer.last().endsWith("/system/bin/settings put global development_settings_enabled 0"))
        assertTrue(wireless.last().startsWith("unset CLASSPATH QTOOLS_DAEMON_APK QTOOLS_DAEMON_TOKEN; "))
        assertTrue(runCatching{DebuggingDisablePolicy.command("adb_wifi_enabled; id",true)}.isFailure)
    }
    @Test fun writesOnceAndChecksActualShellValues(){
        val calls=mutableListOf<String>()
        val values=mutableMapOf("adb_wifi_enabled" to "1","development_settings_enabled" to "1")
        val results=DebuggingDisablePolicy.execute("both"){args->
            val command=args.last();calls.add(command)
            val key=if(command.contains("adb_wifi_enabled"))"adb_wifi_enabled" else "development_settings_enabled"
            if(command.contains(" put ")){values[key]="0";""}else values.getValue(key)
        }
        assertEquals(listOf("adb_wifi_enabled","development_settings_enabled"),results.map{it.key})
        assertTrue(results.all{it.attempted&&it.before=="1"&&it.after=="0"&&it.writeError==null})
        assertEquals(2,calls.count{it.contains(" put ")})
        assertTrue(calls.first{it.contains(" put ")}.endsWith("adb_wifi_enabled 0"))
        val skipped=DebuggingDisablePolicy.execute("both"){args->assertFalse(args.last().contains(" put "));"0"}
        assertTrue(skipped.all{!it.attempted&&it.after=="0"})
    }
    @Test fun reportsZeroExitErrorAndDoesNotRepeatWrite(){
        var writes=0
        val result=DebuggingDisablePolicy.execute("wireless"){args->
            if(args.last().contains(" put ")){writes++;"Permission denial"}else "1"
        }.single()
        assertEquals(1,writes)
        assertEquals("1",result.after)
        assertTrue(result.writeError.orEmpty().contains("Permission denial"))
    }
}
