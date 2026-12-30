package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DaemonExclusiveWorkTest {
    @Test fun slowOperationDoesNotHoldControlLockAndRejectsOverlap(){
        val lock=Any()
        val gate=DaemonExclusiveWork(lock)
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val worker=Executors.newFixedThreadPool(2)
        try{
            val slow=worker.submit<Int>{gate.run({},{
                entered.countDown()
                check(release.await(5,TimeUnit.SECONDS))
                7
            })}
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            val control=worker.submit<Boolean>{synchronized(lock){gate.busy()}}
            assertTrue(control.get(1,TimeUnit.SECONDS))
            assertTrue(runCatching{gate.run({},{9})}.isFailure)
            release.countDown()
            assertEquals(7,slow.get(2,TimeUnit.SECONDS).toInt())
            assertFalse(gate.busy())
            assertTrue(runCatching{gate.run({},{error("fixture")})}.isFailure)
            assertFalse(gate.busy())
            assertTrue(runCatching{gate.run({error("invalid")},{9})}.isFailure)
            assertFalse(gate.busy())
            assertEquals(11,gate.run({},{11}))
        }finally{
            release.countDown()
            worker.shutdownNow()
        }
    }
}
