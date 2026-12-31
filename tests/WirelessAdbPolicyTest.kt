package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class WirelessAdbPolicyTest {
    @Test fun codeValidation(){
        assertTrue(WirelessAdbPolicy.validCode("012345"))
        for(code in listOf("12345","1234567","abcdef","123 45","１２３４５６",""))assertFalse(WirelessAdbPolicy.validCode(code))
        assertEquals(37123 to "012345",WirelessAdbPolicy.reply("012345",37123))
        assertEquals(37123 to "012345",WirelessAdbPolicy.reply(" 012345 ",37123))
    }
    @Test fun badPortsAndEndpointsRejected(){
        for(raw in listOf("0 123456","65536 123456","192.168.1.1 123456","1 12","1 123456 extra","37123 012345","abcdef")) {
            try{WirelessAdbPolicy.reply(raw,37123);fail("Invalid reply accepted")}catch(_:IllegalArgumentException){}
        }
        try{WirelessAdbPolicy.reply("123456",0);fail("Undiscovered pairing endpoint accepted")}catch(_:IllegalArgumentException){}
        assertFalse(WirelessAdbPolicy.validPort(0));assertTrue(WirelessAdbPolicy.validPort(65535))
    }
    @Test fun candidateSelectionWhenOemHidesPort(){
        assertEquals(37123,WirelessAdbPolicy.connectionPort(37123))
        assertEquals(37123,WirelessAdbPolicy.connectionPort(0,37123))
        assertEquals(37123,WirelessAdbPolicy.connectionPort(37123,41234))
        for(port in listOf(0,-1,65536)){
            try{WirelessAdbPolicy.connectionPort(port);fail("Invalid port accepted")}catch(_:IllegalStateException){}
        }
    }
    @Test fun shellWitnessOneUse(){
        val witness=WirelessAdbPolicy.Witness(100)
        val challenge=DaemonWire.hex(witness.nonce())
        val receipt=witness.answer(challenge,10)
        assertNotEquals(challenge,receipt)
        try{witness.answer(challenge,11);fail("Replayed challenge accepted")}catch(_:IllegalStateException){}
        witness.verify(receipt,12)
        try{witness.verify(receipt,13);fail("Replayed receipt accepted")}catch(_:IllegalStateException){}
    }
    @Test fun shellWitnessRejectsUnauthenticatedAndExpiredReplies(){
        val fake="00".repeat(32)
        val unanswered=WirelessAdbPolicy.Witness(100)
        try{unanswered.verify(fake,10);fail("Unanswered challenge accepted")}catch(_:IllegalStateException){}
        val wrong=WirelessAdbPolicy.Witness(100)
        try{wrong.answer(fake,10);fail("Incorrect challenge accepted")}catch(_:IllegalStateException){}
        val receipt=wrong.answer(DaemonWire.hex(wrong.nonce()),20)
        val forged=(if(receipt[0]=='0')"1" else "0")+receipt.substring(1)
        try{wrong.verify(forged,21);fail("Forged receipt accepted")}catch(_:IllegalStateException){}
        val expired=WirelessAdbPolicy.Witness(100)
        try{expired.answer(DaemonWire.hex(expired.nonce()),100);fail("Expired challenge accepted")}catch(_:IllegalStateException){}
        val late=WirelessAdbPolicy.Witness(100)
        val reply=late.answer(DaemonWire.hex(late.nonce()),99)
        try{late.verify(reply,100);fail("Expired receipt accepted")}catch(_:IllegalStateException){}
    }
    @Test fun warningLinesDoNotBreakRealReceipt(){
        val witness=WirelessAdbPolicy.Witness(100)
        val nonce=witness.nonce()
        val command=WirelessAdbPolicy.witnessCommand("com.qtools"+".originos",nonce)
        assertEquals("exec:/system/bin/content call --user 0 --uri content://com.qtools"+".originos.wireless-witness --method verifyWireless --arg "+DaemonWire.hex(nonce),command)
        val receipt=witness.answer(DaemonWire.hex(nonce),10)
        val result="Result: Bundle[{status="+receipt+"}]"
        val output="Warning: app_process diagnostic\r\n"+result+"\r\nVendor log after result\n"
        witness.verify(WirelessAdbPolicy.witnessReceipt(output),12)
    }
    @Test fun receiptParserRejectsMalformedAndAmbiguousResults(){
        val token="ab".repeat(32)
        val valid="Result: Bundle[{status="+token+"}]"
        for(raw in listOf("",token,"Warning: "+token,"QTools ADB helper failed",valid+"\n"+valid,
            "Result: Bundle[{status=bad}]\n"+valid,"Result: Bundle[{status="+token+", other=x}]",
            valid+"\n"+"x".repeat(WirelessAdbPolicy.MAX_RESPONSE_BYTES))){
            try{WirelessAdbPolicy.witnessReceipt(raw);fail("Malformed receipt accepted")}catch(_:IllegalStateException){}catch(_:IllegalArgumentException){}
        }
        assertEquals(token,WirelessAdbPolicy.witnessReceipt(valid))
    }
    @Test fun commandRejectsArbitraryTargetsAndChallengeSizes(){
        for(pkg in listOf("com.example.fake","com.qtools"+".originos; id")){
            try{WirelessAdbPolicy.witnessCommand(pkg,ByteArray(32));fail("Invalid target accepted")}catch(_:IllegalArgumentException){}
        }
        try{WirelessAdbPolicy.witnessCommand("com.qtools"+".originos",ByteArray(31));fail("Invalid challenge accepted")}catch(_:IllegalArgumentException){}
    }
    @Test fun launcherMarkerRequiresUniqueLine(){
        val marker=WirelessAdbPolicy.START_MARKER
        assertEquals(marker,WirelessAdbPolicy.uniqueResponse("diagnostic\n"+marker+"\r\n"){it==marker})
        for(raw in listOf("Warning: "+marker,marker+"\n"+marker,"")){
            try{WirelessAdbPolicy.uniqueResponse(raw){it==marker};fail("Invalid marker accepted")}catch(_:IllegalStateException){}
        }
    }
    @Test fun launcherCommandIsFixed(){
        val apk="/data/app/~~AbCd==/com.qtools.originos-EfGh==/base.apk"
        val entry="com.qtools.QToolsAdbLauncher"
        val launch=WirelessAdbPolicy.command(apk,entry,"--launch")
        assertTrue(launch.startsWith("exec:CLASSPATH="))
        assertTrue(launch.endsWith(" --launch"))
        assertTrue(WirelessAdbPolicy.command(apk,entry,"--recover").endsWith(" --recover"))
        assertFalse(launch.contains("QTOOLS_DAEMON_TOKEN"))
        for(bad in listOf("/sdcard/base.apk","/data/app/a';id;'/base.apk","/data/app/a\n/base.apk")){
            try{WirelessAdbPolicy.command(bad,entry,"--launch");fail("Unsafe APK accepted")}catch(_:IllegalArgumentException){}
        }
        try{WirelessAdbPolicy.command(apk,entry,"--arbitrary");fail("Unsafe mode accepted")}catch(_:IllegalArgumentException){}
    }
}
