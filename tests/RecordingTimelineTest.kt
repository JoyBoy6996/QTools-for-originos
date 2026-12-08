package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class RecordingTimelineTest {
    @Test fun exactBoundariesAndStablePages(){
        val t=RecordingTimeline()
        for(i in 1..60)t.add("game",(i-1)*1_000_000_000L/60,i*1_000_000_000L/60)
        assertEquals(0,t.through())
        t.add("game",1_000_000_000L,1_020_000_000L)
        assertEquals(1,t.through())
        val first=t.page(0,1).single()
        assertEquals(0,first.index);assertEquals(60L,first.frames)
        assertEquals(60.0,first.fps,0.0001);assertTrue(first.valid)
        assertEquals(1000.0,first.coverageMs,0.001)
        t.finish(1020);assertEquals(2,t.through())
        assertEquals(first,t.page(0,1).single());assertFalse(t.page(1,2).single().valid)
        assertEquals(1L,t.stats().count)
        assertEquals(60.0,t.stats().min!!,0.001)
    }
    @Test fun gapsAndMixedWindowsDoNotBecomeValidFps(){
        val t=RecordingTimeline()
        t.add("game",0,400_000_000);t.discontinuity()
        t.add("other",500_000_000,1_000_000_000)
        t.add("other",2_000_000_000,3_000_000_000)
        t.finish(4000)
        val p=t.page(0,4)
        assertEquals(listOf(0,2),p.map{it.index})
        assertFalse(p[0].valid);assertTrue(p[1].valid)
        assertNotEquals(p[0].segment,p[1].segment)
    }
    @Test fun capDoesNotStopSummaryAndPagesRemainBounded(){
        val t=RecordingTimeline()
        for(i in 0..7200)t.add("game",i*1_000_000_000L,(i+1)*1_000_000_000L)
        t.finish(7201000)
        assertEquals(7200,t.through());assertEquals(7201L,t.stats().count)
        assertEquals(256,t.page(0,256).size)
        assertEquals(32,t.page(7168,7200).size)
        try{t.page(0,257);fail("Oversized page accepted")}catch(_:IllegalArgumentException){}
    }
}
