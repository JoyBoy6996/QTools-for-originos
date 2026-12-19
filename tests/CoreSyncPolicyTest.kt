package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class CoreSyncPolicyTest {
    @Test fun calibratedNineResourcesAndNativeUnits(){
        val r=CoreSyncPolicy.resources
        assertEquals(9,r.size)
        assertEquals(9,r.map{it.opcode}.distinct().size)
        val bounds=r.map{CoreSyncPolicy.Bounds(350000,it.referenceMax)}
        for(p in CoreSyncPolicy.Profile.entries){
            val values=CoreSyncPolicy.targets(bounds,p)
            val expected=r.map{when(p){CoreSyncPolicy.Profile.Low->it.low;CoreSyncPolicy.Profile.Medium->it.medium;CoreSyncPolicy.Profile.High->it.referenceMax}}
            assertEquals(expected,values)
            val args=CoreSyncPolicy.acquireArgs(90,values)
            assertEquals("5400000",args[5]);assertEquals("18",args[7])
            assertEquals((values[0]/1000).toString(),args[11])
            assertEquals(values[4].toString(),args[27])
        }
        assertEquals(600000L,CoreSyncPolicy.durationMs(10))
        assertEquals(5400000L,CoreSyncPolicy.durationMs(90))
        for(v in listOf(-1,0,9,11,91,Int.MAX_VALUE))assertTrue(runCatching{CoreSyncPolicy.durationMs(v)}.isFailure)
    }
    @Test fun dynamicCapsAndSteps(){
        for(r in CoreSyncPolicy.resources){
            val cap=r.referenceMax/2
            val b=CoreSyncPolicy.Bounds(1,cap)
            val low=CoreSyncPolicy.target(r,b,CoreSyncPolicy.Profile.Low)
            val med=CoreSyncPolicy.target(r,b,CoreSyncPolicy.Profile.Medium)
            assertTrue(low in 1..med&&med<=cap)
            assertEquals(cap,CoreSyncPolicy.target(r,b,CoreSyncPolicy.Profile.High))
        }
        val r=CoreSyncPolicy.resources.first()
        val b=CoreSyncPolicy.Bounds(441600,1785600,listOf(441600,748800,1190400,1785600))
        assertEquals(748800,CoreSyncPolicy.target(r,b,CoreSyncPolicy.Profile.Low))
        assertTrue(runCatching{CoreSyncPolicy.Bounds(300,200)}.isFailure)
        assertTrue(runCatching{CoreSyncPolicy.number("NaN")}.isFailure)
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
    @Test fun handleExpiryAndThermals(){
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
        assertEquals(3,CoreSyncPolicy.thermal("Thermal Status: 3"))
        assertNull(CoreSyncPolicy.thermal("Thermal Status: 3\nThermal Status: 0"))
        assertEquals(123,CoreSyncPolicy.pid("PID: 123"))
        assertNull(CoreSyncPolicy.pid("PID: 123\nPID: 456"))
    }
}
