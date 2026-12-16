package com.qtools.originos
import org.junit.Test
import org.junit.Assert.*

class RamCleanPolicyTest {
    private val pkg="com.example.game"
    private val row=RamProcessParser.Row(677,10562,pkg,209564)
    private val text="""
  Process OOM control (1 total, non-act at 9, non-svc at 9):
    Proc #21: cch  +25 b/ /CEM  -------T-  t: 0 677:com.example.game/u0a562 (cch-empty)
        oom: max=1001 curRaw=925 setRaw=925 cur=925 set=925
        state: cur=CEM  set=CEM  lastRss=124MB lastCachedRss=124MB
        cached=true empty=true hasAboveClient=false
""".trimIndent()
    private fun allowed(raw:String=text,rows:List<RamProcessParser.Row> = listOf(row),services:Set<String> = emptySet(),protected:Set<String> = emptySet(),mode:String="smart")=
        RamCleanPolicy.eligible(pkg,10562,mode,rows,RamCleanPolicy.oom(raw),services,protected)
    @Test fun cachedEmptyOnly(){
        assertTrue(allowed())
        assertFalse(allowed(text.replace("cached=true","cached=false")))
        assertFalse(allowed(text.replace("hasAboveClient=false","hasAboveClient=true")))
        assertTrue(runCatching{RamCleanPolicy.oom(text+"\n cached=true empty=true hasAboveClient=false")}.isFailure)
        assertFalse(allowed(text.replace("925","435")))
        assertFalse(allowed(text.replace("empty=true","empty=false")))
        assertTrue(allowed(text.replace("empty=true","empty=false"),mode="deep"))
    }
    @Test fun rejectsAmbiguityAndProtected(){
        assertFalse(allowed(services=setOf(pkg)))
        assertFalse(allowed(protected=setOf(pkg)))
        assertFalse(allowed(rows=listOf(row.copy(uid=10563))))
        assertFalse(allowed(rows=listOf(row,row.copy(pid=678,name="com.other"))))
        assertFalse(allowed(rows=listOf(row,row.copy(pid=678,uid=99000,name=pkg+":isolated"))))
        assertFalse(allowed(text.replace("u0a562","u0a563")))
        assertTrue(runCatching{RamCleanPolicy.oom(text.replace("1 total","2 total"))}.isFailure)
    }
    @Test fun serviceIdentity(){
        assertEquals(setOf(pkg),RamCleanPolicy.services("ACTIVITY MANAGER SERVICES\n * ServiceRecord{abcd u0 com.example.game/.Service}"))
        assertTrue(runCatching{RamCleanPolicy.services("Permission Denial")}.isFailure)
        assertTrue(runCatching{RamCleanPolicy.services("ACTIVITY MANAGER SERVICES\n * ServiceRecord{unknown}")}.isFailure)
    }
}
