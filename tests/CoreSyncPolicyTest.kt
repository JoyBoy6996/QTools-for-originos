package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class CoreSyncPolicyTest {
    @Test fun adaptiveProfilesAndNativeUnits(){
        val map=CoreSyncPolicy.resources
        val bounds=map.map{CoreSyncPolicy.Bounds(1,it.referenceMax,listOf(it.referenceMax/4,it.referenceMax/2,it.referenceMax))}
        val low=CoreSyncPolicy.targets(map,bounds,CoreSyncPolicy.Profile.Low)
        val medium=CoreSyncPolicy.targets(map,bounds,CoreSyncPolicy.Profile.Medium)
        val high=CoreSyncPolicy.targets(map,bounds,CoreSyncPolicy.Profile.High)
        assertTrue(low.indices.all{low[it]<=medium[it]&&medium[it]<=high[it]})
        val args=CoreSyncPolicy.acquireArgs(map,5400000,high)
        assertEquals("5400000",args[5]);assertEquals("18",args[7])
        assertEquals((high[0]/1000).toString(),args[11])
        assertEquals(high[4].toString(),args[27])
        assertEquals(600000L,CoreSyncPolicy.durationMs(10))
        assertEquals(5400000L,CoreSyncPolicy.durationMs(90))
        for(v in listOf(-1,0,9,11,91,Int.MAX_VALUE))assertTrue(runCatching{CoreSyncPolicy.durationMs(v)}.isFailure)
    }
    @Test fun neo9PartialMappingAndProbe(){
        val map=CoreSyncPolicy.candidates(CoreSyncPolicy.NEO9_FINGERPRINT)
        assertEquals(1,map.size)
        val r=map.single()
        assertEquals("3 4 5 6",r.cores)
        assertEquals(1082130432,r.opcode)
        val b=CoreSyncPolicy.Bounds(614400,2803200,listOf(614400,729600,1056000,1920000,2803200))
        assertEquals(1056000,CoreSyncPolicy.target(r,b,CoreSyncPolicy.Profile.Low))
        assertEquals(1920000,CoreSyncPolicy.target(r,b,CoreSyncPolicy.Profile.Medium))
        assertEquals(2803200,CoreSyncPolicy.target(r,b,CoreSyncPolicy.Profile.High))
        assertEquals(729600,CoreSyncPolicy.testTarget(r,b))
        val args=CoreSyncPolicy.acquireArgs(map,CoreSyncPolicy.TEST_MS,listOf(729600))
        assertEquals("10000",args[5]);assertEquals("2",args[7])
        assertEquals(listOf(0),CoreSyncPolicy.responsive(listOf(614400),listOf(729600),listOf(CoreSyncPolicy.Bounds(729600,2803200))))
        assertTrue(CoreSyncPolicy.recovered(listOf(614400),listOf(b)))
        assertFalse(CoreSyncPolicy.recovered(listOf(614400),listOf(CoreSyncPolicy.Bounds(729600,2803200))))
        assertTrue(CoreSyncPolicy.candidates("unknown").isEmpty())
        assertTrue(runCatching{CoreSyncPolicy.resolve(CoreSyncPolicy.NEO9_FINGERPRINT,listOf(CoreSyncPolicy.resources.first().path))}.isFailure)
        assertTrue(runCatching{CoreSyncPolicy.target(r,CoreSyncPolicy.Bounds(1,1000000),CoreSyncPolicy.Profile.Low)}.isFailure)
        assertTrue(runCatching{CoreSyncPolicy.Bounds(300,200)}.isFailure)
    }
    @Test fun parseAndNeverGuessHandles(){
        assertEquals(1820547,CoreSyncPolicy.handle("Result: Parcel(\t00000000 001bc783   '........')"))
        assertTrue(CoreSyncPolicy.released("Result: Parcel(\t00000000 00000000   '........')"))
        for(raw in listOf("","Result: Parcel( 00000000 00000000 '........')","Result: Parcel( 00000000 ffffffff '........')","Result: Parcel( 00000001 001bc783 '........')","garbage Result: Parcel( 00000000 001bc783 '........')")){
            assertTrue(runCatching{CoreSyncPolicy.handle(raw)}.isFailure)
        }
        assertFalse(CoreSyncPolicy.released("Result: Parcel( 00000000 00000001 '........')"))
        assertEquals(listOf("/system/bin/service","call","vendor.vivoperfservice","2","i32","123"),CoreSyncPolicy.releaseArgs(123))
    }
    @Test fun reinstallJournalResetOnlyWhenNoLiveForeignRequest(){
        val current="01234567-89ab-cdef-0123-456789abcdef"
        val old="12345678-9abc-def0-1234-56789abcdef0"
        assertTrue(CoreSyncPolicy.canResetForeignJournal(current,null,null))
        assertTrue(CoreSyncPolicy.canResetForeignJournal(current,old,null))
        assertTrue(CoreSyncPolicy.canResetForeignJournal(current,null,old))
        assertFalse(CoreSyncPolicy.canResetForeignJournal(current,current,null))
        assertFalse(CoreSyncPolicy.canResetForeignJournal(current,null,current))
        assertFalse(CoreSyncPolicy.canResetForeignJournal(current,old,current))
        assertFalse(CoreSyncPolicy.canResetForeignJournal(current,"invalid",null))
        assertFalse(CoreSyncPolicy.canResetForeignJournal("",null,null))
    }
    @Test fun handleExpiryAndServiceIdentity(){
        assertTrue(CoreSyncPolicy.canRelease(100,100,10))
        assertFalse(CoreSyncPolicy.canRelease(590100,100,10))
        assertFalse(CoreSyncPolicy.canRelease(99,100,10))
        assertTrue(CoreSyncPolicy.expectedExpiryReached(630000,630000))
        val r=CoreSyncPolicy.resources
        val before=r.map{100}
        val targets=r.map{it.referenceMax}
        assertTrue(CoreSyncPolicy.expiryEvidence(before,targets,r.map{CoreSyncPolicy.Bounds(100,it.referenceMax)}))
        assertTrue(CoreSyncPolicy.expiryEvidence(before,targets,r.map{CoreSyncPolicy.Bounds(100,it.referenceMax-1)}))
        assertFalse(CoreSyncPolicy.expiryEvidence(before,targets,r.map{CoreSyncPolicy.Bounds(it.referenceMax-1,it.referenceMax-1)}))
        assertFalse(CoreSyncPolicy.expiryEvidence(before,targets,r.map{CoreSyncPolicy.Bounds(it.referenceMax,it.referenceMax)}))
        assertFalse(CoreSyncPolicy.expiryEvidence(targets,targets,r.map{CoreSyncPolicy.Bounds(100,it.referenceMax)}))
        assertEquals(123,CoreSyncPolicy.pid("PID: 123"))
        assertNull(CoreSyncPolicy.pid("PID: 123\nPID: 456"))
    }
}
