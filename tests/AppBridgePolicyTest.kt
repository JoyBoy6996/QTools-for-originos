package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class AppBridgePolicyTest {
    @Test fun classificationIsFailClosed() {
        assertEquals("candidate", AppBridgePolicy.classify(true,true,true,true,true,true))
        assertEquals("not_candidate", AppBridgePolicy.classify(false,false,false,true,true,true))
        assertEquals("unsupported_profile", AppBridgePolicy.classify(true,true,true,true,false,true))
        assertEquals("disabled_app", AppBridgePolicy.classify(true,true,true,false,true,true))
        assertEquals("ambiguous_uid", AppBridgePolicy.classify(true,true,true,true,true,false))
        assertEquals("missing_api_permission", AppBridgePolicy.classify(false,true,true,true,true,true))
        assertEquals("missing_provider", AppBridgePolicy.classify(true,false,false,true,true,true))
        assertEquals("invalid_provider", AppBridgePolicy.classify(true,true,false,true,true,true))
    }
    @Test fun authorityMatchesExactly() {
        assertTrue(AppBridgePolicy.matchesAuthority("com.example.shizuku","com.example"))
        assertTrue(AppBridgePolicy.matchesAuthority("other;com.example.shizuku","com.example"))
        assertFalse(AppBridgePolicy.matchesAuthority("evil.com.example.shizuku","com.example"))
        assertFalse(AppBridgePolicy.matchesAuthority("com.example.shizuku.evil","com.example"))
        assertFalse(AppBridgePolicy.matchesAuthority(null,"com.example"))
    }
}
