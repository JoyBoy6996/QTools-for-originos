package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class DeviceCompatibilityTest {
    @Test fun otaVersionAndProductVariantDoNotChangeDevice(){
        val old="iQOO/I2405i/I2405:17/OLD/123:user/release-keys"
        val new="iQOO/I2405T/I2405:18/NEW/456:user/release-keys"
        assertTrue(DeviceCompatibility.sameDevice(old,new))
        assertFalse(DeviceCompatibility.sameDevice(old,"iQOO/I2501i/I2501:17/NEW/456:user/release-keys"))
        assertFalse(DeviceCompatibility.sameDevice(old,"vivo/I2405i/I2405:17/NEW/456:user/release-keys"))
        assertFalse(DeviceCompatibility.sameDevice(null,new))
        assertFalse(DeviceCompatibility.sameDevice("malformed",new))
    }
}
