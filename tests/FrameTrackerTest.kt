package com.qstats.originos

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
        assertNull(t.fps)
        assertEquals(0L, t.frames)
        t.accept(frames(20,40))
        assertEquals(10L,t.frames)
        t.resetLayer()
        t.accept(frames(0,5))
        assertNull(t.fps)
        assertEquals(2,t.gaps)
        assertEquals(10L,t.frames)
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
}
