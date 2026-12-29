package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class CommunityVerificationTest {
    @Test fun freshInstallAndUpdatesResetButSameInstallResumes(){
        val p=CommunityVerificationPolicy
        assertEquals(CommunityVerificationPolicy.State("install-a"),p.restore("install-a",null,0,false))
        assertEquals(CommunityVerificationPolicy.State("install-a",3,false),p.restore("install-a","install-a",3,false))
        assertEquals(CommunityVerificationPolicy.State("install-a",7,true),p.restore("install-a","install-a",7,true))
        assertEquals(CommunityVerificationPolicy.State("install-b"),p.restore("install-b","install-a",7,true))
        assertEquals(CommunityVerificationPolicy.State("install-c"),p.restore("install-c","install-a",7,true))
        assertEquals(CommunityVerificationPolicy.State("install-a"),p.restore("install-a","install-a",99,true))
        assertFalse(p.restore("install-a","install-a",3,true).completed)
    }
    @Test fun allThreeVisitsRequiredAndOrderIndependent(){
        val p=CommunityVerificationPolicy
        val initial=CommunityVerificationPolicy.State("install-a")
        // A rejected/failed open does not call this transition.
        assertEquals(0,initial.opened)
        assertTrue(runCatching{p.complete(initial,initial.install)}.isFailure)
        val s=p.opened(initial,initial.install,"repository")
        assertEquals(s,p.opened(s,initial.install,"repository"))
        val two=p.opened(s,initial.install,"support")
        assertTrue(runCatching{p.complete(two,initial.install)}.isFailure)
        val all=p.opened(two,initial.install,"channel")
        assertEquals(p.ALL,all.opened)
        assertFalse(all.completed)
        assertTrue(p.complete(all,initial.install).completed)
        assertTrue(runCatching{p.opened(initial,"old-install","support")}.isFailure)
        assertTrue(runCatching{p.complete(all,"old-install")}.isFailure)
        assertTrue(runCatching{p.opened(initial,initial.install,"donate")}.isFailure)
    }
}
