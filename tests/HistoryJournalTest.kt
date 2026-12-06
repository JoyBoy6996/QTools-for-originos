package com.qstats.originos

import org.junit.Assert.*
import org.junit.Test

class HistoryJournalTest {
    private fun sample(segment: Int, frames: Long, ms: Double, fps: Double? = 60.0,
        pkg: String = "game.first") = HistorySample(pkg, segment, frames, ms, fps, "{}")

    @Test fun checkpointsAreThrottledAndStopFlushesLatest() {
        val writes = mutableListOf<HistoryEntry>()
        val j = HistoryJournal(writes::add)
        j.begin("run")
        j.accept(sample(0,0,0.0),100,100)
        assertTrue(writes.isEmpty())
        j.accept(sample(0,60,1000.0),1000,1000)
        j.accept(sample(0,120,2000.0),2000,2000)
        assertEquals(1,writes.size)
        j.accept(sample(0,360,6000.0),6000,6000)
        assertEquals(2,writes.size)
        j.accept(sample(0,420,7000.0,null),7000,7000,"completed")
        assertEquals(3,writes.size)
        assertEquals("run:0",writes.last().id)
        assertEquals(420L,writes.last().sample.frames)
        assertEquals("completed",writes.last().status)
        assertEquals(2,writes.last().points.size)
    }

    @Test fun archivesFinalizeOnlyOnceAndDoNotMixGames() {
        val writes = mutableListOf<HistoryEntry>()
        val j = HistoryJournal(writes::add)
        j.begin("run")
        j.accept(sample(0,60,1000.0),1000,1000)
        val finalA = sample(0,180,3000.0,null)
        j.accept(finalA,3000,3000,"switched")
        j.accept(finalA,3001,3001,"switched")
        j.accept(sample(1,144,1000.0,144.0,"game.second"),4000,4000)
        j.accept(sample(1,288,2000.0,144.0,"game.second"),5000,5000)
        j.finish("interrupted")
        assertEquals(4,writes.size)
        val final = writes.filter { it.status != "recording" }
        assertEquals(listOf("run:0","run:1"),final.map { it.id })
        assertEquals(listOf(180L,288L),final.map { it.sample.frames })
        assertEquals(listOf("game.first","game.second"),final.map { it.pkg })
        assertEquals(listOf("switched","interrupted"),final.map { it.status })
        assertTrue(final[1].points.all { it.fps == 144.0 })
        j.begin("new")
        j.accept(sample(0,60,1000.0),6000,6000)
        assertEquals("new:0",writes.last().id)
    }

    @Test fun regressionAndChartMemoryAreBounded() {
        val writes = mutableListOf<HistoryEntry>()
        val j = HistoryJournal(writes::add,flushMs=Long.MAX_VALUE,pointMs=1.0)
        j.begin("run")
        for(i in 1..800) j.accept(sample(0,i.toLong(),i.toDouble()),i.toLong(),i.toLong())
        j.accept(sample(0,1,1.0),900,900)
        j.accept(sample(0,900,5.0),901,901)
        j.finish("completed")
        assertEquals(800L,writes.last().sample.frames)
        assertEquals(720,writes.last().points.size)
        assertEquals(81.0,writes.last().points.first().ms,0.001)
    }

    @Test fun failedWriteRetriesAndNewRunCannotReuseOldStats() {
        val writes = mutableListOf<HistoryEntry>()
        var fail = true
        val j = HistoryJournal({ if(fail) error("disk full") else writes.add(it) })
        j.begin("old")
        try { j.accept(sample(0,60,1000.0),1,1); fail("Expected write failure") } catch (_: IllegalStateException) {}
        fail = false
        j.accept(sample(0,120,2000.0),2,2)
        assertEquals(120L,writes.last().sample.frames)
        fail = true
        try { j.begin("new"); fail("Expected finalization failure") } catch (_: IllegalStateException) {}
        fail = false
        j.accept(sample(0,144,1000.0,144.0,"game.second"),3,3)
        assertEquals("new:0",writes.last().id)
        assertEquals("game.second",writes.last().pkg)
    }
}
