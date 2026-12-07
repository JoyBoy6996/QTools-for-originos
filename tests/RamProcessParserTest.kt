package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class RamProcessParserTest {
    @Test fun psKeepsUnknownAndDeduplicates(){
        val rows=RamProcessParser.parsePs(" PID UID RSS NAME\n 1 0 200 init\n 25 10123 4096 com.example:remote\n 26 10123 - com.example\n 25 10123 4096 duplicate\n junk")
        assertEquals(3,rows.size)
        assertEquals(4096L,rows[1].rssKiB)
        assertNull(rows[2].rssKiB)
        assertEquals(10123,rows[1].uid)
        assertTrue(runCatching{RamProcessParser.parsePs("UID PID NAME\n0 1 init")}.isFailure)
    }
    @Test fun onlyMatchingPssSectionIsParsed(){
        val rows=RamProcessParser.parsePs("PID UID RSS NAME\n 25 10123 4096 com.example:remote\n 26 10123 5000 com.example\n 27 0 1000 init")
        val pss=RamProcessParser.parsePss("""
            Total RSS by OOM adjustment:
                4,096K: com.example:remote (pid 25)
            Total PSS by OOM adjustment:
                2,000K: com.example:remote (pid 25 / activities) (12K in swap)
                900K: wrong.process (pid 26)
                300K: init (pid 27)
                100K: not.running (pid 88)
            Total PSS by category:
                123K: com.example (pid 26)
        """.trimIndent(),rows)
        assertEquals(mapOf(25 to 2000L,27 to 300L),pss)
        assertTrue(RamProcessParser.parsePss("Total RSS by process:\n 4096K: com.example:remote (pid 25)",rows).isEmpty())
    }
    @Test fun typedOperationsOnly(){
        assertTrue("ram.processes" in DaemonWire.operations)
        assertTrue("ram.boost" in DaemonWire.operations)
        assertFalse("ram.forceStop" in DaemonWire.operations)
    }
}
