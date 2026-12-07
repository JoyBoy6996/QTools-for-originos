package com.qtools.originos
import org.junit.Test
import org.junit.Assert.*

class DaemonWireTest {
    @Test fun tagsBindDirectionNoncesAndPayload(){
        val k=DaemonWire.random();val a=DaemonWire.random();val b=DaemonWire.random();val p="status".toByteArray()
        val tag=DaemonWire.tag(k,"request",a,b,p)
        assertTrue(DaemonWire.equal(tag,DaemonWire.tag(k,"request",a,b,p)))
        assertFalse(DaemonWire.equal(tag,DaemonWire.tag(k,"request",DaemonWire.random(),b,p)))
        assertFalse(DaemonWire.equal(tag,DaemonWire.tag(k,"response",a,b,p)))
        assertFalse(DaemonWire.equal(tag,DaemonWire.tag(DaemonWire.random(),"request",a,b,p)))
        assertFalse(DaemonWire.equal(tag,DaemonWire.tag(k,"request",a,b,"stop".toByteArray())))
        assertFalse(DaemonWire.equal(tag,DaemonWire.tag(k,"request",b,a,p)))
    }
    @Test fun encryptedMessagesRejectTamperingReplayAndWrongKey(){
        val k=DaemonWire.random();val sn=DaemonWire.random();val cn=DaemonWire.random()
        val plain="status".toByteArray()
        val sealed=DaemonWire.seal(k,"request",sn,cn,plain)
        assertArrayEquals(plain,DaemonWire.open(k,"request",sn,cn,sealed))
        assertFalse(sealed.contentEquals(plain))
        val corrupt=sealed.clone().also{it[0]=(it[0].toInt() xor 1).toByte()}
        assertTrue(runCatching{DaemonWire.open(k,"request",sn,cn,corrupt)}.isFailure)
        assertTrue(runCatching{DaemonWire.open(k,"request",DaemonWire.random(),cn,sealed)}.isFailure)
        assertTrue(runCatching{DaemonWire.open(DaemonWire.random(),"request",sn,cn,sealed)}.isFailure)
        assertTrue(runCatching{DaemonWire.open(k,"response",sn,cn,sealed)}.isFailure)
        val proof=DaemonWire.tag(k,"server-proof",sn,cn)
        assertFalse(DaemonWire.equal(proof,DaemonWire.tag(k,"server-proof",sn,DaemonWire.random())))
    }
    @Test fun strictKeyAndFrameBounds(){
        val k=DaemonWire.random();assertArrayEquals(k,DaemonWire.key(DaemonWire.hex(k)))
        for(s in listOf("","a".repeat(63),"z".repeat(64)))assertTrue(runCatching{DaemonWire.key(s)}.isFailure)
        for(n in listOf(-1,0,DaemonWire.MAX_REQUEST+1))assertTrue(runCatching{DaemonWire.header(n,DaemonWire.MAX_REQUEST)}.isFailure)
        assertEquals(64,DaemonWire.length(DaemonWire.header(64,DaemonWire.MAX_REQUEST),DaemonWire.MAX_REQUEST))
        assertTrue(runCatching{DaemonWire.length(byteArrayOf(-1,-1,-1,-1),DaemonWire.MAX_REQUEST)}.isFailure)
        assertFalse("shell" in DaemonWire.operations);assertFalse("exec" in DaemonWire.operations)
    }
}
