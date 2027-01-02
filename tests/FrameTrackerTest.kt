package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class FrameTrackerTest {
    private val step = 16_666_667L
    private fun frames(from: Int, to: Int) = (from..to).map { 1_000_000_000L + it * step }
    @Test fun overlappingAndStale() {
        val t = FrameTracker()
        t.accept(frames(0, 30))
        assertNull(t.fps)
        t.accept(frames(0, 60) + listOf(0L, Long.MAX_VALUE, frames(60,60).first()))
        assertEquals(30L, t.frames)
        assertEquals(60.0, t.fps!!, 0.001)
        t.accept(frames(0,60))
        assertEquals(0.0, t.fps!!, 0.0)
        assertEquals(30L, t.frames)
        t.accept(frames(0, 61).mapIndexed { i, v -> if (i == 61) v + 500_000_000 else v })
        assertTrue(t.fps!! < 2)
        assertEquals(31L, t.intervals)
    }
    @Test fun missingOverlapAndLayerChange() {
        val t = FrameTracker()
        t.accept(frames(0,10))
        t.accept(frames(20,30))
        assertEquals(1, t.gaps)
        assertEquals(60.0, t.fps!!, 0.001)
        assertEquals(10L, t.frames)
        assertEquals(1,t.overlapLosses)
        t.accept(frames(20,40))
        assertEquals(20L,t.frames)
        t.resetLayer()
        t.accept(frames(0,5))
        assertNull(t.fps)
        assertEquals(2,t.gaps)
        assertEquals(1,t.layerChanges)
        assertEquals(20L,t.frames)
    }
    @Test fun olderLayerHistoryCannotBeCountedTwice() {
        val t = FrameTracker()
        t.accept(frames(0,10))
        t.accept(frames(0,40))
        t.resetLayer()
        t.accept(frames(0,15))
        t.accept(frames(0,35))
        assertEquals(30L,t.frames)
        assertNull(t.fps)
        t.accept(frames(30,45))
        assertNull(t.fps)
        t.accept(frames(30,55))
        assertEquals(40L,t.frames)
        assertEquals(40 * step / 1e6,t.observedMs,0.001)
    }
    @Test fun highRefreshRolloverRetainsKnownIntervals() {
        val t = FrameTracker()
        val step120 = 8_333_333L
        fun batch(first: Int, last: Int) = (first..last).map { 1_000_000_000L + it * step120 }
        t.accept(batch(0,62))
        t.accept(batch(70,132))
        assertEquals(62L,t.frames)
        assertEquals(1,t.overlapLosses)
        assertEquals(120.0,t.fps!!,0.001)
        t.accept(batch(100,162))
        assertEquals(92L,t.frames)
        assertEquals(120.0,t.average!!,0.001)
        t.accept(batch(200,200))
        assertNull(t.fps)
        assertEquals(92L,t.frames)
        assertEquals(2,t.overlapLosses)
    }
    @Test fun sustainedHighRefreshOverlappingBuffers() {
        val t = FrameTracker()
        val step144 = 6_944_444L
        fun batch(end: Int) = (maxOf(0,end-62)..end).map { 1_000_000_000L + it * step144 }
        t.accept(batch(62))
        for (end in 92..6062 step 30) t.accept(batch(end))
        assertEquals(6000L,t.frames)
        assertEquals(0,t.gaps)
        assertEquals(144.0,t.average!!,0.001)
        assertEquals(144.0,t.low!!,0.001)
        assertEquals(120,t.graph.size)
    }
    @Test fun lowAndAverage() {
        val t = FrameTracker()
        val times = mutableListOf(1_000_000_000L)
        repeat(100) { times.add(times.last() + if (it == 99) 50_000_000L else 10_000_000L) }
        t.accept(times.take(1))
        t.accept(times)
        assertEquals(20.0,t.low!!,0.001)
        assertEquals(100e9 / 1_040_000_000,t.average!!,0.001)
        assertEquals(100,t.graph.size)
    }
    @Test fun emptyInvalidAndHighRefresh() {
        val t = FrameTracker()
        t.accept(listOf(0L,Long.MAX_VALUE,-1L))
        assertNull(t.fps)
        val times = (0..72).map { 1_000_000_000L + it * 6_944_444L }
        t.accept(times.take(1))
        t.accept(times.reversed())
        assertEquals(144.0,t.fps!!,0.001)
        assertNull(t.low)
    }
    @Test fun systemForegroundHistoryUsesOnlyFreshIntervals() {
        val t = FrameTracker()
        val accepted = mutableListOf<Pair<Long,Long>>()
        t.acceptForeground(frames(0,10),frames(5,5).single()) { a,b -> accepted.add(a to b) }
        assertEquals(5L,t.frames)
        assertEquals(60.0,t.fps!!,0.001)
        assertEquals(frames(5,5).single(),accepted.first().first)
        t.acceptForeground(frames(0,12),frames(5,5).single())
        assertEquals(7L,t.frames)
        t.resetLayer()
        t.acceptForeground(frames(0,12),frames(5,5).single())
        assertNull(t.fps)
        assertEquals(7L,t.frames)
        t.acceptForeground(frames(10,16),frames(5,5).single())
        assertEquals(10L,t.frames)
    }
    @Test fun foregroundStaticPollsDoNotInventFramesOrDiscardMeasuredFreeze() {
        val t=FrameTracker()
        val first=frames(0,2)
        t.acceptForeground(first,first.first())
        repeat(10){t.acceptForeground(first,first.first())}
        assertEquals(2L,t.frames)
        assertEquals(0.0,t.fps!!,0.0)
        t.acceptForeground(first+listOf(first.last()+2_000_000_000L),first.first())
        assertEquals(3L,t.frames)
        assertEquals(0.5,t.fps!!,0.001)
        assertEquals(2000.0,t.graph.last(),0.001)
    }
    @Test fun aFreezeCannotInflateRingSamplingBudget() {
        val ordinary=(0..62).map{1_000_000_000L+it*6_944_444L}
        val stalled=ordinary.mapIndexed{i,v->if(i>=10)v+5_000_000_000L else v}
        assertEquals(430.555528,SamplingPolicy.effectiveSpanMs(stalled),0.001)
        assertTrue(SamplingPolicy.delayMs("monitoring",SamplingPolicy.effectiveSpanMs(stalled),20,false)<200)
    }
}
