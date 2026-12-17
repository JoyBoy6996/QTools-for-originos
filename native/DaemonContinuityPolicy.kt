package com.qtools.originos

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/** Fixed one-shot handover contract. No executable path or command in the payload. */
internal object DaemonContinuityPolicy {
    const val OP="domain.handover"
    const val REQUIRED="domain_update_required"
    const val MODE="--handover-stdin"
    const val READY=81
    const val COMMIT=67
    const val PREPARE_MS=30000L
    const val REQUEST_MS=45000L
    const val VERIFY_MS=18000L
    const val COMMIT_MS=45000L
    const val RETRY_MS=5000L
    private const val MAGIC=0x51444831
    private const val MAX_APK=1024L*1024*1024
    data class Authorization(val key:ByteArray,val uid:Int,val digest:ByteArray,val signers:String){
        fun erase(){key.fill(0);digest.fill(0)}
    }
    fun validUid(uid:Int)=uid in 10000..19999
    fun validPath(path:String)=path.startsWith("/data/app/")&&path.endsWith("/base.apk")&&
        path.length<=1024&&path.split('/').drop(1).none{it.isEmpty()||it=="."||it==".."}&&
        path.none{it.isISOControl()}
    fun validSigners(signers:String):Boolean {
        val members=signers.split(',')
        return members.size in 1..8&&members==members.distinct().sorted()&&
            members.all{it.length==64&&it.all{c->c in "0123456789abcdef"}}
    }
    fun requireTarget(requested:String,installed:String,oldApk:String,oldUid:Int,installedUid:Int,oldSigners:String,newSigners:String){
        require(validPath(requested)&&requested==installed&&requested!=oldApk){"Installed update path mismatch"}
        require(validUid(oldUid)&&oldUid==installedUid){"Application UID changed"}
        require(validSigners(oldSigners)&&oldSigners==newSigners){"Application signing certificate changed"}
    }
    fun write(out:DataOutputStream,auth:Authorization){
        require(auth.key.size==32&&auth.digest.size==32&&validUid(auth.uid)&&validSigners(auth.signers))
        out.writeInt(MAGIC);out.writeInt(auth.uid);out.write(auth.key);out.write(auth.digest);out.writeUTF(auth.signers);out.flush()
    }
    fun read(input:DataInputStream):Authorization {
        require(input.readInt()==MAGIC){"Invalid handover authorization"}
        val uid=input.readInt();require(validUid(uid))
        val key=ByteArray(32);val digest=ByteArray(32)
        try{
            input.readFully(key);input.readFully(digest)
            val signers=input.readUTF();require(validSigners(signers))
            return Authorization(key,uid,digest,signers)
        }catch(e:Exception){key.fill(0);digest.fill(0);throw e}
    }
    fun digest(file:File):ByteArray {
        val size=file.length();require(size in 1..MAX_APK)
        val sha=MessageDigest.getInstance("SHA-256")
        var total=0L
        file.inputStream().use{src->
            val buf=ByteArray(65536)
            while(true){
                check(!Thread.currentThread().isInterrupted){"Handover cancelled"}
                val n=src.read(buf);if(n<0)break
                total+=n;require(total<=size);sha.update(buf,0,n)
            }
        }
        check(total==size&&file.length()==size){"Installed APK changed during verification"}
        return sha.digest()
    }
}
