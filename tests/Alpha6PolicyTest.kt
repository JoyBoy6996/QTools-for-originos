package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class Alpha6PolicyTest {
    @Test fun exactNetworkTargetsAndLegacyRecovery(){
        val nr=NetworkLockTargets.flat(NetworkLockTargets.NR)
        val band=NetworkLockTargets.flat(NetworkLockTargets.BAND)
        val old=NetworkLockTargets.flat(NetworkLockTargets.LEGACY)
        assertEquals("com.vivo.networkstate/com.vivo.networkstate.RATLockActivity",nr)
        assertTrue(NetworkLockTargets.launchAllowed(nr))
        assertTrue(NetworkLockTargets.launchAllowed(band))
        assertFalse(NetworkLockTargets.launchAllowed(old))
        assertTrue(NetworkLockTargets.recoveryAllowed(old))
        assertFalse(NetworkLockTargets.launchAllowed("com.other/com.other.RATLockActivity"))
        assertFalse(NetworkLockTargets.recoveryAllowed("com.vivo.networkstate/com.vivo.networkstate.BandLockExtActivity"))
    }
    @Test fun opacityOnlyAffectsBackground(){
        assertEquals(0,OverlayPolicy.backgroundAlpha(0))
        assertEquals(128,OverlayPolicy.backgroundAlpha(50))
        assertEquals(191,OverlayPolicy.backgroundAlpha(75))
        assertEquals(255,OverlayPolicy.backgroundAlpha(100))
        assertEquals(0,OverlayPolicy.backgroundAlpha(-1))
        assertEquals(255,OverlayPolicy.backgroundAlpha(101))
    }
}
