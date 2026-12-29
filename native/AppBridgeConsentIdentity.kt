package com.qtools.originos

import android.content.pm.PackageInfo
import java.security.MessageDigest

/** Consent applies only to the exact package installation shown in the UI. */
internal data class AppBridgeConsentIdentity(
    val pkg:String,val uid:Int,val signature:String,val installed:Long,val updated:Long,val apk:String,val version:Long
){
    fun token():String=AppBridgeConsentPolicy.fingerprint(listOf(pkg,uid.toString(),signature,installed.toString(),updated.toString(),apk,version.toString()))
    companion object {
        fun from(info:PackageInfo):AppBridgeConsentIdentity {
            val app=checkNotNull(info.applicationInfo)
            val signatures=checkNotNull(info.signingInfo).apkContentsSigners
            check(signatures.isNotEmpty()){"Client signing identity unavailable"}
            val signers=signatures.map{AppBridgeConsentPolicy.hash(it.toByteArray())}.sorted().joinToString(",")
            return AppBridgeConsentIdentity(info.packageName,app.uid,signers,info.firstInstallTime,info.lastUpdateTime,app.sourceDir,info.longVersionCode)
        }
    }
}

/** Pure validation used by the owner UI and worker; never a persisted grant. */
internal object AppBridgeConsentPolicy {
    private val packagePattern=Regex("[A-Za-z0-9_.]{3,255}")
    private val tokenPattern=Regex("[a-f0-9]{64}")
    fun hash(bytes:ByteArray):String=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    fun fingerprint(fields:List<String>):String=hash(fields.joinToString(""){it.length.toString()+":"+it}.toByteArray(Charsets.UTF_8))
    fun parse(value:String):Pair<String,String>{
        val pkg=value.substringBefore(':')
        val token=value.substringAfter(':',"")
        require(packagePattern.matches(pkg)&&tokenPattern.matches(token)){"Invalid app approval"}
        return pkg to token
    }
    fun matches(current:String,confirmed:String):Boolean=tokenPattern.matches(current)&&tokenPattern.matches(confirmed)&&
        MessageDigest.isEqual(current.toByteArray(Charsets.US_ASCII),confirmed.toByteArray(Charsets.US_ASCII))
}
