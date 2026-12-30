package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class FrameEngineReliabilityTest {
    @Test fun retryRecoversAfterTransientFailureWithoutSpinning(){
        var now=1000L
        val retry=FrameEngineRetry({now})
        assertTrue(retry.ready())
        retry.failed()
        now=5999L
        assertFalse(retry.ready())
        now=6000L
        assertTrue(retry.ready())
        retry.connected()
        assertTrue(retry.ready())
        retry.failed()
        assertFalse(retry.ready())
    }
    @Test fun staleJournalRequiresVerifiedCurrentOwner(){
        assertTrue(FrameEngineJournalOwner.accepts(10123,10123){error("unchanged owner")})
        assertTrue(FrameEngineJournalOwner.accepts(10123,10456){10456})
        assertFalse(FrameEngineJournalOwner.accepts(10123,10456){10123})
        assertFalse(FrameEngineJournalOwner.accepts(2000,10456){10456})
        assertFalse(FrameEngineJournalOwner.accepts(10123,2000){2000})
    }
    @Test fun eventDuringHeartbeatAndBetweenDrainAndReleaseIsNotLost(){
        val wake=FrameEngineWakeups()
        wake.signal()
        assertTrue(wake.acquire())
        assertTrue(wake.consume())
        wake.signal()
        assertFalse(wake.acquire())
        assertTrue(wake.consume())
        assertFalse(wake.consume())
        wake.signal()
        wake.release()
        assertTrue(wake.pending())
        assertTrue(wake.acquire())
        assertTrue(wake.consume())
        wake.release()
        assertFalse(wake.pending())
    }
}
