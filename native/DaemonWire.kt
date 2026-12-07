package com.qtools.originos

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.nio.ByteBuffer

/** Pure JVM protocol primitives; no generic execution opcode. */
internal object DaemonWire {
    const val VERSION=1
    const val NONCE=32
    const val MAX_REQUEST=65536
    const val MAX_REPLY=2097152
    const val SOCKET="qtools-privilege-v1"
    val operations=setOf("status","stop","hardware","fps.start","fps.auto","fps.system","fps.snapshot","fps.stop","fps.record","fps.recordStop","fps.segments","fps.layers","fps.timeStats","game.inspect","game.apply","game.reset")
    private val rng=SecureRandom()
    fun random()=ByteArray(NONCE).also{rng.nextBytes(it)}
    fun hex(b:ByteArray)=b.joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    fun key(s:String):ByteArray {
        require(s.length==64&&s.all{it in '0'..'9'||it in 'a'..'f'||it in 'A'..'F'}){"Invalid activation key"}
        return ByteArray(32){s.substring(it*2,it*2+2).toInt(16).toByte()}
    }
    fun tag(key:ByteArray,domain:String,vararg parts:ByteArray):ByteArray {
        require(key.size==32&&domain in setOf("request","response"))
        val mac=Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key,"HmacSHA256"))
        mac.update(("QTools-daemon-v1/"+domain).toByteArray(Charsets.US_ASCII))
        for(p in parts){mac.update(ByteBuffer.allocate(4).putInt(p.size).array());mac.update(p)}
        return mac.doFinal()
    }
    fun equal(a:ByteArray,b:ByteArray)=MessageDigest.isEqual(a,b)
    fun length(header:ByteArray,max:Int):Int {
        require(header.size==4)
        val n=ByteBuffer.wrap(header).int
        require(n in 1..max){"Invalid frame size"}
        return n
    }
    fun header(size:Int,max:Int):ByteArray {
        require(size in 1..max){"Frame too large"}
        return ByteBuffer.allocate(4).putInt(size).array()
    }
}
