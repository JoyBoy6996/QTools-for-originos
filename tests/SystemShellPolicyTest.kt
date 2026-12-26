package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class SystemShellPolicyTest {
    @Test fun acceptsOnlyFixedDiagnosticArgv(){
        assertEquals(listOf("/system/bin/id","-u"),SystemShellPolicy.argv("id -u"))
        assertEquals(listOf("/system/bin/wm","size"),SystemShellPolicy.argv("wm size"))
        assertEquals(listOf("/system/bin/cat","/proc/meminfo"),SystemShellPolicy.argv("cat /proc/meminfo"))
        assertEquals(listOf("/system/bin/getprop","ro.product.model"),SystemShellPolicy.argv("  getprop\tro.product.model "))
    }
    @Test fun rejectsMutationAndShellSyntax(){
        for(command in listOf("", "id; id", "id\nid", "id\u0000", "id | cat", "wm size 1080x2400",
            "sh -c id", "getprop", "settings put system example 1", "cat /data/system/packages.xml",
            "id > /sdcard/log", "id && id", "id"+" ".repeat(256))){
            assertTrue(command,runCatching{SystemShellPolicy.argv(command)}.isFailure)
        }
    }
    @Test fun systemBrokerDoesNotShareDomainPortOrOperations(){
        assertEquals(1000,SystemShellPolicy.UID)
        assertNotEquals(DaemonWire.PORT,SystemShellPolicy.PORT)
        assertTrue(SystemShellPolicy.operations.none{it in DaemonWire.operations&&it!="stop"})
        assertFalse(SystemShellPolicy.operations.contains("exec"))
    }
}
