package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class ManualActivationPolicyTest {
    private val token=ByteArray(32){it.toByte()}
    private val nonce=ByteArray(32){(31-it).toByte()}
    private val entry="com.qtools.QToolsAdbLauncher"
    private fun rejects(block:()->Unit)=assertTrue(runCatching(block).isFailure)
    @Test fun commandsAreFixedAndUseStdin(){
        val android=ManualActivationPolicy.command("android",token,entry)
        val computer=ManualActivationPolicy.command("computer",token,entry)
        val prefix="adb shell -T \"echo "
        val suffix=" | /system/bin/toybox base64 -d | /system/bin/sh\""
        assertTrue(computer.startsWith(prefix)&&computer.endsWith(suffix))
        assertEquals(android,String(java.util.Base64.getDecoder().decode(computer.removePrefix(prefix).removeSuffix(suffix)),Charsets.UTF_8))
        assertTrue(android.contains("pm path --user 0"))
        assertTrue(android.contains("printf"))
        assertTrue(android.endsWith(ManualActivationPolicy.MODE))
        assertTrue(android.contains(DaemonWire.hex(token)))
        rejects{ManualActivationPolicy.command("other",token,entry)}
        rejects{ManualActivationPolicy.command("android",token,"arbitrary.Entry")}
    }
    @Test fun strictTokenPipeInput(){
        val raw=(DaemonWire.hex(token)+"\n").toByteArray()
        assertArrayEquals(token,ManualActivationPolicy.readToken(ByteArrayInputStream(raw)))
        rejects{ManualActivationPolicy.readToken(ByteArrayInputStream(raw.copyOf(64)))}
        rejects{ManualActivationPolicy.readToken(ByteArrayInputStream(raw+byteArrayOf(0)))}
        rejects{ManualActivationPolicy.readToken(ByteArrayInputStream("z".repeat(64).plus("\n").toByteArray()))}
    }
    @Test fun ticketCanOnlyBeUsedOnceAndBeforeExpiry(){
        val ticket=ManualActivationPolicy.Ticket(token.clone(),100)
        val proof=ManualActivationPolicy.proof(token,nonce)
        assertArrayEquals(token,ticket.take(99,nonce,proof))
        rejects{ticket.take(99,nonce,proof)}
        val expired=ManualActivationPolicy.Ticket(token.clone(),100)
        rejects{expired.take(100,nonce,proof)}
        val cancelled=ManualActivationPolicy.Ticket(token.clone(),100);cancelled.erase()
        rejects{cancelled.take(10,nonce,proof)}
    }
    @Test fun invalidProofDoesNotClaimTicket(){
        val ticket=ManualActivationPolicy.Ticket(token.clone(),100)
        rejects{ticket.take(10,nonce,ByteArray(32))}
        rejects{ticket.take(10,ByteArray(32),ManualActivationPolicy.proof(token,nonce))}
        assertArrayEquals(token,ticket.take(10,nonce,ManualActivationPolicy.proof(token,nonce)))
    }
    @Test fun acceptsOnlyExactBoundedContentResponse(){
        val encoded="a".repeat(ManualActivationPolicy.ENVELOPE_BYTES*2)
        val expected=Regex("[0-9a-f]{"+encoded.length+"}")
        assertEquals(encoded,ManualActivationPolicy.response("Result: Bundle[{payload="+encoded+"}]\n","payload",expected))
        assertEquals("active",ManualActivationPolicy.response("Result: Bundle[{status=active}]","status",Regex("active")))
        rejects{ManualActivationPolicy.response("Result: Bundle[{payload=bad}]","payload",expected)}
        rejects{ManualActivationPolicy.response("Result: Bundle[{status=active}]\nResult: Bundle[{status=active}]","status",Regex("active"))}
        rejects{ManualActivationPolicy.response("error","status",Regex("active"))}
        val rejected=runCatching{ManualActivationPolicy.response("Result: Bundle[{status=ticket_invalid}]","payload",expected)}.exceptionOrNull() as ManualActivationPolicy.Failure
        assertEquals("ticket_invalid",rejected.code)
        assertTrue(rejected.message.orEmpty().contains("fresh command"))
        rejects{ManualActivationPolicy.response("Result: Bundle[{status=unknown_error}]","status",Regex("active"))}
        rejects{ManualActivationPolicy.response("Result: Bundle[{payload="+encoded+"}]\nResult: Bundle[{status=ticket_invalid}]","payload",expected)}
    }
    @Test fun credentialEnvelopeIsAuthenticatedAndNonceBound(){
        val server=DaemonWire.random();val plain=ByteArray(ManualActivationPolicy.PAYLOAD_BYTES){it.toByte()}
        val sealed=DaemonWire.seal(token,"response",server,nonce,plain)
        assertEquals(ManualActivationPolicy.ENVELOPE_BYTES,server.size+sealed.size)
        assertArrayEquals(plain,DaemonWire.open(token,"response",server,nonce,sealed))
        rejects{DaemonWire.open(token,"response",server,DaemonWire.random(),sealed)}
        rejects{DaemonWire.open(DaemonWire.random(),"response",server,nonce,sealed)}
    }
}
