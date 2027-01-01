package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class CoreSyncPolicyTest {
    @Test fun maxTargetsAndNativeUnits(){
        for(map in listOf(CoreSyncPolicy.resources,CoreSyncPolicy.iqoo15Resources)){
            val bounds=map.map{CoreSyncPolicy.Bounds(1,it.referenceMax,listOf(it.referenceMax/4,it.referenceMax/2,it.referenceMax))}
            val max=CoreSyncPolicy.targets(map,bounds)
            assertEquals(map.map{it.referenceMax},max)
            val args=CoreSyncPolicy.acquireArgs(map,5400000,max)
            assertEquals("5400000",args[5]);assertEquals((map.size*2).toString(),args[7])
            assertEquals((max[0]/1000).toString(),args[11])
            assertEquals(max[map.indexOfFirst{!it.cpu}].toString(),args[11+4*map.indexOfFirst{!it.cpu}])
        }
        assertEquals(600000L,CoreSyncPolicy.durationMs(10))
        assertEquals(5400000L,CoreSyncPolicy.durationMs(90))
        for(v in listOf(-1,0,9,11,91,Int.MAX_VALUE))assertTrue(runCatching{CoreSyncPolicy.durationMs(v)}.isFailure)
    }
    @Test fun knownHardwareIndependentOfFirmwareAndLegacyRecovery(){
        val neo10=CoreSyncPolicy.deviceId("I2405","SM8735","sun")
        val iqoo15=CoreSyncPolicy.deviceId("I2501","SM8850","canoe")
        assertEquals(9,CoreSyncPolicy.candidates(neo10).size)
        assertEquals(8,CoreSyncPolicy.candidates(iqoo15).size)
        assertNull(CoreSyncPolicy.deviceId("I2405","SM8850","sun"))
        assertNull(CoreSyncPolicy.deviceId("I2501","SM8850","sun"))
        assertNull(CoreSyncPolicy.deviceId("I2304","SM8550","kalama"))
        val map=CoreSyncPolicy.iqoo15Resources
        assertEquals(listOf(0x40800000,0x40800200,0x4303C000,0x41864000,0x41844000,0x43488000,0x43484000,0x4348C000),map.map{it.opcode})
        assertEquals(map,CoreSyncPolicy.resolveRecord(iqoo15,"new firmware",map.map{it.path}))
        assertEquals(CoreSyncPolicy.resources,CoreSyncPolicy.resolveRecord(neo10,"updated firmware",CoreSyncPolicy.resources.map{it.path}))
        assertEquals(CoreSyncPolicy.resources,CoreSyncPolicy.resolveRecord(null,"iQOO/I2405i/I2405:17/NEW/12345:user/release-keys",CoreSyncPolicy.resources.map{it.path}))
        assertEquals(map,CoreSyncPolicy.resolveRecord(null,"iQOO/I2501i/I2501:18/NEW/12345:user/release-keys",map.map{it.path}))
        assertTrue(runCatching{CoreSyncPolicy.resolveRecord(null,"iQOO/I9999/I9999:18/NEW/12345:user/release-keys",map.map{it.path})}.isFailure)
        assertTrue(runCatching{CoreSyncPolicy.resolveRecord(iqoo15,"new firmware",listOf(CoreSyncPolicy.resources.last().path,CoreSyncPolicy.resources[1].path))}.isFailure)
    }
    @Test fun maxProbeAndRestoration(){
        val r=CoreSyncPolicy.iqoo15Resources.first()
        val b=CoreSyncPolicy.Bounds(537600,2361600,listOf(537600,691200,2361600))
        assertEquals(2361600,CoreSyncPolicy.testTarget(r,b))
        assertNull(CoreSyncPolicy.testTarget(r,CoreSyncPolicy.Bounds(2361600,2361600,listOf(2361600))))
        assertEquals(listOf(0),CoreSyncPolicy.responsive(listOf(537600),listOf(2361600),listOf(CoreSyncPolicy.Bounds(2361600,2361600))))
        assertTrue(CoreSyncPolicy.locksObserved(listOf(2361600),listOf(CoreSyncPolicy.Bounds(2361600,2361600))))
        assertFalse(CoreSyncPolicy.locksObserved(listOf(2361600),listOf(b)))
        assertTrue(CoreSyncPolicy.recovered(listOf(537600),listOf(b)))
        assertFalse(CoreSyncPolicy.recovered(listOf(537600),listOf(CoreSyncPolicy.Bounds(2361600,2361600))))
        assertTrue(runCatching{CoreSyncPolicy.target(r,CoreSyncPolicy.Bounds(1,1000000))}.isFailure)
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
