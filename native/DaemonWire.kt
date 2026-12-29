package com.qtools.originos

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** Pure JVM protocol primitives; no unscoped execution opcode. */
internal object DaemonWire {
    const val VERSION=2
    const val NONCE=32
    const val MAX_REQUEST=65536
    const val MAX_REPLY=2097152
    const val HOST="127.0.0.1"
    const val PORT=49377
    const val GCM_TAG_BYTES=16
    val operations=setOf("bridge.start","bridge.stop","bridge.status","bridge.connect","bridge.authorize","bridge.allow","bridge.deny","bridge.clear","status","resource","stop",DebuggingDisablePolicy.OP,DaemonContinuityPolicy.OP,"hardware","hardware.batch","battery.usage","cpu.apps","fps.start","fps.auto","fps.system","fps.snapshot","fps.stop","fps.record","fps.recordStop","fps.detail","fps.ack","fps.segments","fps.layers","fps.timeStats","game.inspect","game.apply","game.reset","frame.heartbeat","tweaks.exchange","coresync.exchange","shell.identity","shell.start","shell.read","shell.cancel","shell.ack","package.inventory","package.inspect","package.change","package.parts","package.chunk","package.dbState","package.dbBegin","package.dbChunk","package.dbCommit","network.grant","network.assist","ram.processes","ram.boost","compiler.capabilities","compiler.inspect","compiler.start","compiler.poll","compiler.cancel","file.list","file.stat","file.chunk","file.create","file.rename","file.text","file.save","file.enqueue","file.jobs","file.control","file.result","file.clear")
    private val rng=SecureRandom()
    fun random()=ByteArray(NONCE).also{rng.nextBytes(it)}
    fun hex(b:ByteArray)=b.joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    fun key(s:String):ByteArray {
        require(s.length==64&&s.all{it in '0'..'9'||it in 'a'..'f'||it in 'A'..'F'}){"Invalid activation key"}
        return ByteArray(32){s.substring(it*2,it*2+2).toInt(16).toByte()}
    }
    fun tag(key:ByteArray,domain:String,vararg parts:ByteArray):ByteArray {
        require(key.size==32&&domain in setOf("request","response","server-proof","request-key","response-key"))
        val mac=Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key,"HmacSHA256"))
        mac.update(("QTools-daemon-v2/"+domain).toByteArray(Charsets.US_ASCII))
        for(p in parts){mac.update(ByteBuffer.allocate(4).putInt(p.size).array());mac.update(p)}
        return mac.doFinal()
    }
    // One independently derived key per direction and nonce pair; one AEAD message
    // per key. Random 256-bit nonces on both sides prevent session key reuse.
    fun seal(key:ByteArray,domain:String,sn:ByteArray,cn:ByteArray,plain:ByteArray):ByteArray =
        crypt(Cipher.ENCRYPT_MODE,key,domain,sn,cn,plain)
    fun open(key:ByteArray,domain:String,sn:ByteArray,cn:ByteArray,sealed:ByteArray):ByteArray =
        crypt(Cipher.DECRYPT_MODE,key,domain,sn,cn,sealed)
    private fun crypt(mode:Int,key:ByteArray,domain:String,sn:ByteArray,cn:ByteArray,input:ByteArray):ByteArray {
        require(domain in setOf("request","response")&&sn.size==NONCE&&cn.size==NONCE)
        val session=tag(key,domain+"-key",sn,cn)
        try {
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            // Each session/direction key is used exactly once.
            cipher.init(mode,SecretKeySpec(session,"AES"),GCMParameterSpec(128,ByteArray(12)))
            cipher.updateAAD(("QTools-daemon-v2/"+domain).toByteArray(Charsets.US_ASCII))
            return cipher.doFinal(input)
        }finally{session.fill(0)}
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
