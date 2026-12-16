package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class CompilerPolicyTest{
    @Test fun exactOwnedJobAndResult(){
        val id="1c17ceb9-d7d6-4f38-a8e1-f5235a6a0f4c"
        assertEquals(id,CompilerPolicy.jobId("Job running. To cancel it, run 'pm art cancel $id' in a separate shell."))
        assertNull(CompilerPolicy.jobId("Job running. To cancel it, run 'pm art cancel $id; rm' in a separate shell."))
        assertFalse(CompilerPolicy.validId("abc"))
        for(s in listOf("PERFORMED","SKIPPED","CANCELLED","FAILED"))assertEquals(s,CompilerPolicy.finalStatus("Final Status: $s"))
        assertNull(CompilerPolicy.finalStatus("Final Status: SUCCESS"))
    }
    @Test fun primaryAbiReadback(){
        assertEquals(listOf("arm64" to "speed"),CompilerPolicy.statuses(" arm64: [status=speed] [reason=cmdline] [primary-abi]"))
        assertEquals(listOf("arm64" to "verify"),CompilerPolicy.statuses(" arm64: [status=verify] [reason=vdex-dm] [primary-abi]"))
        assertTrue(CompilerPolicy.statuses(" arm64: [status=speed] [reason=cmdline] [secondary-abi]").isEmpty())
        assertTrue(CompilerPolicy.statuses("exit 143").isEmpty())
    }
    @Test fun safetyRejectsMissingAmbiguousOrUnsafe(){
        assertEquals(30 to 399,CompilerPolicy.battery(" level: 30\n scale: 100\n temperature: 399\n"))
        assertNull(CompilerPolicy.battery(" level: 30\n scale: 0\n temperature: 399"))
        assertNull(CompilerPolicy.battery(" level: 30\n level: 100\n scale: 100\n temperature: 399"))
        assertNull(CompilerPolicy.safety(30 to 399,1073741824))
        assertNotNull(CompilerPolicy.safety(29 to 399,1073741824))
        assertNotNull(CompilerPolicy.safety(30 to 400,1073741824))
        assertNotNull(CompilerPolicy.safety(30 to 399,1073741823))
        assertNotNull(CompilerPolicy.safety(null,1073741824))
        assertNotNull(CompilerPolicy.safety(30 to 399,null))
    }
    @Test fun fixedCommands(){
        assertEquals(listOf("/system/bin/pm","compile","-m","speed-profile","-p","PRIORITY_BACKGROUND","--primary-dex","-v","com.example.app"),CompilerPolicy.args("com.example.app","speed-profile"))
        assertEquals(listOf("/system/bin/pm","compile","--reset","com.example.app"),CompilerPolicy.args("com.example.app","reset"))
        assertTrue(runCatching{CompilerPolicy.args("com.example.app;id","speed")}.isFailure)
        assertTrue(runCatching{CompilerPolicy.args("com.example.app","-f")}.isFailure)
        assertFalse(CompilerPolicy.capabilities("speed-profile speed verify"))
        assertTrue(CompilerPolicy.capabilities("speed-profile speed verify PRIORITY_BACKGROUND --primary-dex --reset cancel dump"))
    }
}
