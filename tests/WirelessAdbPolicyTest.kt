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
    @Test fun oldLauncherReceiptParser(){
        val witness=WirelessAdbPolicy.Witness(100)
        val token=witness.answer(DaemonWire.hex(witness.nonce()),10)
        val result="Result: Bundle[{status="+token+"}]"
        witness.verify(WirelessAdbPolicy.witnessReceipt("diagnostic\n"+result+"\n"),12)
        for(raw in listOf("",token,result+"\n"+result,"Result: Bundle[{status=bad}]")){
            try{WirelessAdbPolicy.witnessReceipt(raw);fail("Invalid receipt accepted")}catch(_:IllegalStateException){}
        }
    }
    @Test fun legacyReplyReturnsBeforeStreamCloses(){
        val receipt="ab".repeat(32)
        val marker=WirelessAdbPolicy.START_MARKER
        // A raw exec peer can leave the stream open after the acknowledgement.
        // Any attempt to read beyond the final newline must fail this test.
        for(expected in listOf(receipt,marker,"2000","{\"stopped\":0,\"remaining\":0}")){
            val bytes=("diagnostic\r\n"+expected+"\r\n").toByteArray()
            val input=object:java.io.InputStream(){
                private var i=0
                override fun read():Int{
                    check(i<bytes.size){"Read past the reply newline"}
                    return bytes[i++].toInt() and 255
                }
            }
            assertEquals(expected,WirelessAdbPolicy.readReply(input,{it==expected}){})
        }
    }
    @Test fun helperFailureDoesNotWaitForEof(){
        val bytes="QTools ADB helper failed\n".toByteArray()
        val input=object:java.io.InputStream(){
            private var i=0
            override fun read():Int{
                if(i==bytes.size)throw AssertionError("Read past the failure line")
                return bytes[i++].toInt() and 255
            }
        }
        try{WirelessAdbPolicy.readReply(input,WirelessAdbPolicy::isReceipt){};fail("Helper failure accepted")}
        catch(e:IllegalStateException){assertTrue(e.message.orEmpty().contains("helper failed"))}
    }
    @Test fun unexpectedReplyIsBounded(){
        for(raw in listOf("invalid\n","x".repeat(8192))){
            try{WirelessAdbPolicy.readReply(raw.byteInputStream(),WirelessAdbPolicy::isReceipt){};fail("Invalid reply accepted")}catch(_:IllegalStateException){}
        }
    }
    @Test fun launcherCommandIsFixed(){
        val apk="/data/app/~~AbCd==/com.qtools.originos-EfGh==/base.apk"
        val entry="com.qtools.QToolsAdbLauncher"
        val launch=WirelessAdbPolicy.command(apk,entry,"--launch")
        assertTrue(launch.startsWith("exec:CLASSPATH="))
        assertTrue(launch.endsWith(" --launch"))
        assertTrue(WirelessAdbPolicy.command(apk,entry,"--verify").endsWith(" --verify"))
        assertFalse(launch.contains("QTOOLS_DAEMON_TOKEN"))
        for(bad in listOf("/sdcard/base.apk","/data/app/a';id;'/base.apk","/data/app/a\n/base.apk")){
            try{WirelessAdbPolicy.command(bad,entry,"--launch");fail("Unsafe APK accepted")}catch(_:IllegalArgumentException){}
        }
        try{WirelessAdbPolicy.command(apk,entry,"--arbitrary");fail("Unsafe mode accepted")}catch(_:IllegalArgumentException){}
    }
}
