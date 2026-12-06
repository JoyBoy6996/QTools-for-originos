package com.qstats.originos

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.ceil
import kotlin.random.Random

class SamplingOptimizationTest {
    @Test fun policyReservesHistoryAndBacksOffOutsideGames() {
        assertEquals(380L, SamplingPolicy.delayMs("monitoring", 1033.3, 20, false))
        assertEquals(173L, SamplingPolicy.delayMs("monitoring", 430.5, 20, false))
        assertEquals(50L, SamplingPolicy.delayMs("monitoring", 430.5, 1700, false))
        assertEquals(100L, SamplingPolicy.delayMs("monitoring", 430.5, 20, true))
        assertEquals(400L, SamplingPolicy.delayMs("paused", 430.5, 20, false))
        assertEquals(350L, SamplingPolicy.delayMs("searching", 0.0, 0, false))
    }

    @Test fun rollingPercentileMatchesSortingReferenceThroughEviction() {
        val tracker = FrameTracker()
        val random = Random(42)
        val history = ArrayList<Long>()
        var now = 1_000_000_000L
        tracker.accept(listOf(now))
        repeat(500) {
            val batch = mutableListOf(now)
            repeat(30) {
                val delta = if (random.nextInt(100) == 0) 100_000_000L else 6_900_000L + random.nextInt(100_000)
                history.add(delta)
                now += delta
                batch.add(now)
            }
            tracker.accept(batch)
            val recent = history.takeLast(6000)
            if (recent.size >= 100) {
                val count = ceil(recent.size * .01).toInt()
                val expected = 1e9 / recent.sortedDescending().take(count).average()
                assertEquals(expected, tracker.low!!, 1e-9)
            }
            assertEquals(recent.takeLast(120).map { it / 1e6 }, tracker.graph)
        }
        assertEquals(15000L, tracker.frames)
        val min = tracker.minimum
        tracker.accept(listOf(now))
        assertEquals(0.0, tracker.fps!!, 0.0)
        assertEquals(1L, tracker.idleSamples)
        assertEquals(min, tracker.minimum)
    }

    @Test fun commandDeadlineAndBoundedOutput() {
        DumpRunner(deadlineMs = 200, maxChars = 16).use { runner ->
            assertEquals("ok", runner.run(listOf("sh", "-c", "printf ok")))
            assertTrue(runCatching { runner.run(listOf("sh", "-c", "printf 12345678901234567890")) }.isFailure)
            val before = System.nanoTime()
            val error = runCatching { runner.run(listOf("sh", "-c", "exec sleep 3")) }.exceptionOrNull()
            assertTrue(error?.message?.contains("timed out") == true)
            assertTrue((System.nanoTime() - before) / 1e9 < 2.5)
            assertEquals("ok", runner.run(listOf("sh", "-c", "printf ok")))
        }
    }
}
