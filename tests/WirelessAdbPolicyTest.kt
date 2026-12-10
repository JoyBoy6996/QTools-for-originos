package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class WirelessAdbPolicyTest {
    @Test fun codeValidation(){
        assertTrue(WirelessAdbPolicy.validCode("012345"))
        for(code in listOf("12345","1234567","abcdef","123 45","１２３４５６",""))assertFalse(WirelessAdbPolicy.validCode(code))
        assertEquals(37123 to "012345",WirelessAdbPolicy.reply("012345",37123))
        assertEquals(37123 to "012345",WirelessAdbPolicy.reply("37123 012345",0))
    }
    @Test fun badPortsAndEndpointsRejected(){
        for(raw in listOf("0 123456","65536 123456","192.168.1.1 123456","123456","1 12","1 123456 extra")) {
            try{WirelessAdbPolicy.reply(raw,0);fail("Invalid reply accepted")}catch(_:IllegalArgumentException){}
        }
        assertFalse(WirelessAdbPolicy.validPort(0));assertTrue(WirelessAdbPolicy.validPort(65535))
    }
    @Test fun authenticatedEndpointSelection(){
        assertEquals(37123,WirelessAdbPolicy.connectionPort(37123,0,0))
        assertEquals(37123,WirelessAdbPolicy.connectionPort(0,37123,0))
        try{WirelessAdbPolicy.connectionPort(37123,37124,0);fail("Mismatched port accepted")}catch(_:IllegalArgumentException){}
        try{WirelessAdbPolicy.connectionPort(0,0,37123);fail("Unverified discovery accepted")}catch(_:IllegalStateException){}
    }
    @Test fun launcherCommandIsFixed(){
        val apk="/data/app/~~AbCd==/com.qtools.originos-EfGh==/base.apk"
        val entry="com.qtools.QToolsAdbLauncher"
        val launch=WirelessAdbPolicy.command(apk,entry,"--launch")
        assertTrue(launch.startsWith("exec:CLASSPATH="))
        assertTrue(launch.endsWith(" --launch"))
        assertFalse(launch.contains("QTOOLS_DAEMON_TOKEN"))
        for(bad in listOf("/sdcard/base.apk","/data/app/a';id;'/base.apk","/data/app/a\n/base.apk")){
            try{WirelessAdbPolicy.command(bad,entry,"--launch");fail("Unsafe APK accepted")}catch(_:IllegalArgumentException){}
        }
        try{WirelessAdbPolicy.command(apk,entry,"--arbitrary");fail("Unsafe mode accepted")}catch(_:IllegalArgumentException){}
    }
}
