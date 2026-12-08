package com.qtools.originos

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.File
import java.io.InputStream
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Calendar
import javax.security.auth.x500.X500Principal

internal object ApkSigningEngine{
 private const val ALIAS="qtools_apk_editor_v1"
 private data class Key(val privateKey:PrivateKey,val certificates:List<X509Certificate>)
 private fun read(store:KeyStore,alias:String,pass:CharArray?):Key{
  val key=store.getKey(alias,pass) as? PrivateKey?:error("No signing key")
  require(key.algorithm in setOf("RSA","EC"))
  val chain=store.getCertificateChain(alias)?.map{it as? X509Certificate?:error("Invalid certificate")}.orEmpty();require(chain.isNotEmpty());return Key(key,chain)
 }
 @Synchronized private fun local():Key{
  val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
  if(!store.containsAlias(ALIAS)){
   val g=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA,"AndroidKeyStore")
   g.initialize(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY).setKeySize(2048)
    .setDigests(KeyProperties.DIGEST_SHA1,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA512)
    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,KeyProperties.SIGNATURE_PADDING_RSA_PSS)
    .setCertificateSubject(X500Principal("CN=QTools Local APK Editor")).setCertificateSerialNumber(java.math.BigInteger.ONE)
    .setCertificateNotBefore(java.util.Date()).setCertificateNotAfter(Calendar.getInstance().apply{add(Calendar.YEAR,25)}.time).build())
   g.generateKeyPair()
  }
  return read(store,ALIAS,null)
 }
 fun sign(input:File,output:File,custom:InputStream?,password:CharArray,alias:String,minSdk:Int,split:Boolean=false):String{
  val key=if(custom==null)local()else{
   val store=KeyStore.getInstance("PKCS12");custom.use{store.load(it,password)}
   val aliases=java.util.Collections.list(store.aliases()).filter{store.isKeyEntry(it)}
   val selected=alias.ifBlank{aliases.singleOrNull()?:error("Enter the key alias")};require(selected in aliases);read(store,selected,password)
  }
  val signer=ApkSigner.SignerConfig.Builder("QTOOLS",key.privateKey,key.certificates).build()
  val builder=ApkSigner.Builder(listOf(signer)).setInputApk(input).setOutputApk(output).setV1SigningEnabled(minSdk<24).setV2SigningEnabled(true).setV3SigningEnabled(true).setV4SigningEnabled(false).setOtherSignersSignaturesPreserved(false)
  if(split)builder.setMinSdkVersion(minSdk)
  builder.build().sign()
  val verifier=ApkVerifier.Builder(output)
  if(split)verifier.setMinCheckedPlatformVersion(minSdk)
  val v=verifier.build().verify()
  check(v.isVerified&&v.isVerifiedUsingV2Scheme&&v.signerCertificates.size==1&&v.signerCertificates[0].encoded.contentEquals(key.certificates[0].encoded)){"APK signature verification failed"}
  return java.security.MessageDigest.getInstance("SHA-256").digest(key.certificates[0].encoded).joinToString(":"){"%02X".format(it.toInt() and 255)}
 }
}
