package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class DiagnosticsPolicyTest {
    @Test fun whitelistAndPrivacy(){
        assertTrue(DiagnosticsPolicy.valid("FPS","open","opened"))
        assertTrue(DiagnosticsPolicy.valid("CoreSync","operation","failure"))
        assertTrue(DiagnosticsPolicy.valid("PrivilegeProvider","activation","success"))
        assertTrue(DiagnosticsPolicy.valid("PrivilegeProvider","provider","domain"))
        assertTrue(DiagnosticsPolicy.valid("none","crash","other"))
        assertFalse(DiagnosticsPolicy.valid("none","open","opened"))
        assertFalse(DiagnosticsPolicy.valid("FPS","provider","domain"))
        assertFalse(DiagnosticsPolicy.valid("com.private.app","operation","success"))
        assertFalse(DiagnosticsPolicy.valid("Shell","operation","private command"))
        assertEquals("I2405",DiagnosticsPolicy.model("vivo","I2405"))
        assertEquals("V2324A",DiagnosticsPolicy.model("iQOO","V2324A"))
        assertEquals("vivo-other",DiagnosticsPolicy.model("vivo","custom phone name"))
        assertEquals("other",DiagnosticsPolicy.model("samsung","SM-S123"))
        assertEquals(17,DiagnosticsPolicy.originMajor("OriginOS 17.0"))
        assertEquals(0,DiagnosticsPolicy.originMajor("PD2453EF_EX_A_17.2.11.5.W30"))
        assertEquals("0.1.70-beta",DiagnosticsPolicy.version("0.1.70-beta"))
        assertEquals("1.0.0",DiagnosticsPolicy.version("1.0.0"))
        assertEquals("unknown",DiagnosticsPolicy.version("private value"))
        assertEquals("null_pointer",DiagnosticsPolicy.crash(NullPointerException("private")))
        assertEquals("other",DiagnosticsPolicy.crash(Exception("private")))
    }
}
