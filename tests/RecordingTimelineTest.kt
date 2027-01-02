package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class RecordingTimelineTest {
    @Test fun crossingFrameCreditsPriorCoverageWithoutDuplicatingFrames(){
        val t=RecordingTimeline(250)
        t.add("game",0,175_000_000)
        t.add("game",175_000_000,315_000_000)
        t.add("game",315_000_000,500_000_000)
        t.finish(500)
        val rows=t.page(0,2)
        assertEquals(3L,rows.sumOf{it.frames})
        assertEquals(500.0,rows.sumOf{it.observedMs},0.001)
        assertEquals(500.0,rows.sumOf{it.coverageMs},0.001)
        assertTrue(rows.all{it.valid})
        assertEquals(250.0,rows.first().lastMs,0.001)
    }
    @Test fun fineDetailPreservesOneSecondStatistics(){
        var now=1_000_000_000L
        val fine=RecordingEngine({now},{0L},fineDetail=true)
        val legacy=RecordingEngine({now},{0L})
        val id=fine.start("game",0).id;legacy.start("game",0)
        repeat(120){i->
            val from=now;now+=if(i==25)100_000_000L else 16_666_667L
            fine.accept("game",from,now);legacy.accept("game",from,now)
        }
        val a=fine.stop()!!;val b=legacy.stop()!!
        assertEquals(2,a.detailVersion);assertEquals(b.sampled,a.sampled)
        assertEquals(b.statistics,a.statistics);assertEquals(b.frames,a.frames)
        assertEquals(b.points,a.points)
        val detail=fine.detail(id,0,a.detailThrough)
        assertEquals(a.frames,detail.sumOf{it.frames})
        assertEquals(100.0,detail.maxOf{it.peakMs},0.001)
        assertTrue(detail.any{it.valid&&it.fps<50})
    }
    @Test fun fineCapAndGaps(){
        val t=RecordingTimeline(250)
        t.add("game",0,250_000_000);t.discontinuity()
        t.add("other",500_000_000,750_000_000);t.finish(1000)
        assertEquals(listOf(0,2),t.page(0,4).map{it.index})
        assertNotEquals(t.page(0,4)[0].segment,t.page(0,4)[1].segment)
        t.clear();t.finish(7_300_000);assertEquals(28800,t.through())
    }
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
        assertNull(p[0].packageName);assertEquals("other",p[1].packageName)
        assertNotEquals(p[0].segment,p[1].segment)
    }
    @Test fun longGamingSessionPreservesSamplesDespiteClockReadJitter(){
        var now=1_000_000_000L;var jitter=0L
        val r=RecordingEngine({now},{0},timerClock={now+1000+jitter})
        val record=r.start("game",0);val base=now
        for(second in 0 until 1634){
            val fps=if(second<180)120 else if(second<300)90 else if(second==800)30 else 60
            for(i in 1..fps){
                val from=base+second*1_000_000_000L+(i-1)*1_000_000_000L/fps
                now=base+second*1_000_000_000L+i*1_000_000_000L/fps
                jitter=(i%13)*1000L;r.accept("game",from,now)
            }
        }
        val end=r.stop()!!
        assertEquals(1634,end.detailThrough);assertEquals(1634L,end.sampled.count)
        assertEquals(30.0,end.sampled.min!!,0.0001);assertEquals(120.0,end.sampled.max!!,0.0001)
        assertTrue(end.points.size<=240);assertEquals(end.frames,end.points.sumOf{it.count})
        val all=(0 until end.detailThrough step 256).flatMap{r.detail(record.id,it,minOf(it+256,end.detailThrough))}
        assertEquals(1634,all.size);assertTrue(all.all{it.valid&&it.packageName=="game"})
        assertEquals(end.frames,all.sumOf{it.frames});assertEquals(30.0,all[800].fps,0.0001)
        assertEquals(end,r.snapshot())
    }
    @Test fun committedPagesCanBeEvictedWithoutChangingStats(){
        val t=RecordingTimeline()
        for(i in 0..299)t.add("game",i*1_000_000_000L,(i+1)*1_000_000_000L)
        t.finish(300000)
        val before=t.stats()
        val suffix=t.page(256,300)
        t.acknowledge(256);t.acknowledge(256);t.acknowledge(10)
        assertEquals(before,t.stats());assertEquals(300,t.through())
        assertEquals(suffix,t.page(256,300))
        try{t.page(0,1);fail("Evicted page looked like a missing sample")}catch(_:IllegalArgumentException){}
        try{t.acknowledge(301);fail("Future data acknowledged")}catch(_:IllegalArgumentException){}
        t.clear();t.add("new",0,1_000_000_000L);t.finish(1000)
        assertEquals(1,t.page(0,1).size)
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
    @Test fun longMeasuredFreezeRetainsActualDurationWithoutInventingFrames() {
        val t=RecordingTimeline(250)
        t.add("game",0,250_000_000)
        t.add("game",250_000_000,20_250_000_000)
        t.add("game",20_250_000_000,20_500_000_000)
        t.finish(20_500)
        val points=t.page(0,t.through())
        assertEquals(3L,points.sumOf{it.frames})
        assertEquals(20_500.0,points.sumOf{it.observedMs},0.001)
        assertEquals(20_000.0,points.maxOf{it.peakMs},0.001)
        assertEquals(listOf(0,80,81),points.map{it.index})
    }
}
