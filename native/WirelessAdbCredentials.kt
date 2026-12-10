package com.qtools.originos

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.math.BigInteger
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.json.JSONObject

/** ADB host identity is distinct from the authenticated Domain key. No plaintext key on disk. */
internal object WirelessAdbCredentials {
    private const val ALIAS="qtools-wireless-adb-wrap-v1"
    data class Identity(val privateKey:PrivateKey,val certificate:X509Certificate)
    private fun file(c:Context)=AtomicFile(File(c.noBackupFilesDir,"wireless-adb-identity-v1"))
    private fun store()=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
    private fun wrappingKey(create:Boolean):SecretKey {
        val old=store().getKey(ALIAS,null) as? SecretKey
        if(old!=null)return old
        check(create){"Saved pairing credentials are unavailable; reset pairing"}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    @Synchronized fun saved(c:Context)=file(c).baseFile.exists()
    @Synchronized fun load(c:Context):Identity? {
        val raw=try{file(c).readFully()}catch(_:FileNotFoundException){return null}
        require(raw.size in 29..16384&&raw[0].toInt()==1){"Invalid pairing credentials"}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,wrappingKey(false),GCMParameterSpec(128,raw.copyOfRange(1,13)))
        cipher.updateAAD("QTools Wireless ADB v1".toByteArray())
        val plain=cipher.doFinal(raw,13,raw.size-13)
        try{
            val json=JSONObject(String(plain,Charsets.UTF_8))
            val encoded=Base64.decode(json.getString("key"),Base64.NO_WRAP)
            try {
                val key=KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(encoded))
                val certificate=CertificateFactory.getInstance("X.509").generateCertificate(
                    Base64.decode(json.getString("certificate"),Base64.NO_WRAP).inputStream()) as X509Certificate
                return Identity(key,certificate)
            }finally{encoded.fill(0)}
        }finally{plain.fill(0)}
    }
    fun generate():Identity {
        val pair=KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}.generateKeyPair()
        val now=System.currentTimeMillis()
        val name=X500Name("CN=QTools Wireless ADB")
        val serial=BigInteger(128,java.security.SecureRandom()).add(BigInteger.ONE)
        val builder=JcaX509v3CertificateBuilder(name,serial,Date(now-60000),
            Date(now+10L*365*24*60*60*1000),name,pair.public)
        val holder=builder.build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
        return Identity(pair.private,JcaX509CertificateConverter().getCertificate(holder))
    }
    @Synchronized fun save(c:Context,id:Identity){
        val key=id.privateKey.encoded
        val plain=try{JSONObject().put("key",Base64.encodeToString(key,Base64.NO_WRAP))
            .put("certificate",Base64.encodeToString(id.certificate.encoded,Base64.NO_WRAP)).toString().toByteArray(Charsets.UTF_8)}
            finally{key.fill(0)}
        try{
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE,wrappingKey(true))
            cipher.updateAAD("QTools Wireless ADB v1".toByteArray())
            check(cipher.iv.size==12)
            val encrypted=cipher.doFinal(plain)
            val storage=file(c)
            val out=storage.startWrite()
            try{out.write(byteArrayOf(1));out.write(cipher.iv);out.write(encrypted);storage.finishWrite(out)}
            catch(e:Exception){storage.failWrite(out);throw e}
        }finally{plain.fill(0)}
    }
    @Synchronized fun reset(c:Context){file(c).delete();check(!file(c).baseFile.exists()){"Could not delete pairing credentials"};store().deleteEntry(ALIAS)}
}
