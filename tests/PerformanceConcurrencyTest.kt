package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PerformanceConcurrencyTest {
    @Test fun hardwareLaneRejectsOverlapAndRecoversAfterFailure(){
        val lane=PerformanceSingleFlight()
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val worker=Executors.newSingleThreadExecutor()
        try{
            val first=worker.submit<Int>{lane.run{entered.countDown();check(release.await(2,TimeUnit.SECONDS));7}}
            assertTrue(entered.await(1,TimeUnit.SECONDS))
            assertTrue(runCatching{lane.run{9}}.isFailure)
            release.countDown()
            assertEquals(7,first.get(2,TimeUnit.SECONDS).toInt())
            assertTrue(runCatching{lane.run{error("fixture")}}.isFailure)
            assertEquals(11,lane.run{11})
        }finally{release.countDown();worker.shutdownNow()}
    }
    @Test fun cancellationDrainsWithinDeadlineAndRestoresInterrupt(){
        val task=java.util.concurrent.FutureTask<Int>{42}
        task.run()
        val wait=PerformanceDeadlineWait(System.nanoTime()+TimeUnit.SECONDS.toNanos(2))
        try{
            Thread.currentThread().interrupt()
            assertEquals(42,wait.await(task).toInt())
            assertTrue(wait.interrupted)
            assertFalse(Thread.currentThread().isInterrupted)
            wait.restoreInterrupt()
            assertTrue(Thread.interrupted())
        }finally{Thread.interrupted()}
    }
    @Test fun pendingRequestCanDrainWithoutRetiringTheLane(){
        val task=java.util.concurrent.FutureTask<Int>{7}
        val worker=Executors.newSingleThreadScheduledExecutor()
        try{
            val wait=PerformanceDeadlineWait(System.nanoTime()+TimeUnit.SECONDS.toNanos(2))
            Thread.currentThread().interrupt()
            worker.schedule(task,50,TimeUnit.MILLISECONDS)
            assertEquals(7,wait.await(task).toInt())
            assertTrue(wait.interrupted)
            wait.restoreInterrupt()
            assertTrue(Thread.interrupted())
        }finally{Thread.interrupted();worker.shutdownNow()}
    }
    @Test fun unfinishedRequestStillTimesOutAfterCancellation(){
        val pending=java.util.concurrent.FutureTask<Int>{7}
        val wait=PerformanceDeadlineWait(System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(50))
        try{
            Thread.currentThread().interrupt()
            assertTrue(runCatching{wait.await(pending)}.exceptionOrNull() is java.util.concurrent.TimeoutException)
            assertTrue(wait.interrupted)
        }finally{wait.restoreInterrupt();Thread.interrupted();pending.cancel(true)}
    }
}
