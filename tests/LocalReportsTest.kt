package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class LocalReportsTest {
    @Test fun namesAreSafeAndUnique(){
        val a=LocalReports.filename("../BGMI / test: 120%",0,"pdf","one")
        val b=LocalReports.filename("../BGMI / test: 120%",0,"pdf","two")
        assertTrue(a.startsWith("BGMI_test_120_"))
        assertTrue(a.endsWith("_one.pdf"))
        assertFalse(a.contains("/"))
        assertFalse(a.contains(".."))
        assertNotEquals(a,b)
        assertTrue(LocalReports.filename("////",0,"png","x").startsWith("QTools_"))
        assertTrue(LocalReports.filename("a".repeat(200),0,"csv","x").length<100)
    }
    @Test fun supportedMimeTypes(){
        assertEquals("application/pdf",LocalReports.mime("pdf"))
        assertEquals("image/png",LocalReports.mime("png"))
        assertEquals("text/csv",LocalReports.mime("csv"))
        assertEquals("application/json",LocalReports.mime("json"))
        try{LocalReports.mime("exe");fail("Unsupported format was accepted")}catch(_:IllegalStateException){}
    }
}
