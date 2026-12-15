package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class CpuAppsTopPolicyTest {
    private val raw="""Tasks: 3 total
    PID UID [%CPU] NAME
    10 10001 90.0 com.example
    11 10002 20.0 com.other
    12 2000 1.0 top

Tasks: 4 total
    PID UID [%CPU] NAME
    10 10001 12.5 com.example
    11 10002 0.0 com.other
    12 2000 1.0 top
    13 10001 6.0 com.example:worker
"""
    @Test fun onlySecondFrameAndZeroVisibility(){
        val rows=CpuAppsTopPolicy.parse(raw)
        assertEquals(4,rows.size)
        assertEquals(12.5,rows.first().corePercent,0.001)
        assertEquals(0.0,rows[1].corePercent,0.001)
        assertEquals("com.example:worker",rows.last().name)
        assertEquals(10001,rows.last().uid)
    }
    @Test fun bracketedSortHeaderWithoutSpaces(){
        val rows=CpuAppsTopPolicy.parse(raw.replace("PID UID [%CPU] NAME","PID UID[%CPU]NAME"))
        assertEquals(4,rows.size)
        assertEquals(12.5,rows.first().corePercent,0.001)
    }
    @Test fun rejectIncompleteAndRestricted(){
        for(input in listOf(raw.substringBefore("Tasks: 4"),raw.replace("10001","2000").replace("10002","2000"),"Permission denied")){
            try{CpuAppsTopPolicy.parse(input);fail("expected unavailable")}catch(_:IllegalStateException){}
        }
    }
}
