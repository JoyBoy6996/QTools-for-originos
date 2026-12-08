package com.qtools.originos

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class ApkSigningEngineTest{
 @Test fun customKeySignsAndVerifiesSyntheticModernApk(){
  val dir=kotlin.io.path.createTempDirectory("qtools-sign-test").toFile()
  val pass="test-only-password".toCharArray()
  try{
   val key=File(dir,"test.p12")
   val keytool=File(System.getProperty("java.home"),"bin/keytool")
   val proc=ProcessBuilder(keytool.absolutePath,"-genkeypair","-alias","test","-keyalg","RSA","-keysize","2048","-validity","365","-dname","CN=QTools Test","-storetype","PKCS12","-keystore",key.absolutePath,"-storepass",String(pass),"-keypass",String(pass),"-noprompt").redirectErrorStream(true).redirectOutput(File(dir,"keytool.log")).start()
   try{assertTrue(proc.waitFor(30,TimeUnit.SECONDS));assertEquals(0,proc.exitValue())}finally{proc.destroyForcibly()}
   val input=File(dir,"input.apk");val output=File(dir,"output.apk")
   val a=ApkModule();a.setLoadDefaultFramework(false)
   try{
    val m=AndroidManifestBlock();a.setManifest(m);m.setPackageName("com.example.fixture");m.setApplicationLabel("Fixture");m.setVersionCode(1);m.setMinSdkVersion(24);m.setTargetSdkVersion(28)
    ApkEditorEngine.write(a,input)
   }finally{a.close()}
   ApkArchivePolicy.validate(input,true)
   val fingerprint=ApkSigningEngine.sign(input,output,key.inputStream(),pass,"test",24)
   assertTrue(fingerprint.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
   ApkArchivePolicy.validate(output,true)
   assertTrue(com.android.apksig.ApkVerifier.Builder(output).build().verify().isVerified)
   assertTrue(runCatching{ApkSigningEngine.sign(input,File(dir,"wrong.apk"),key.inputStream(),"bad-password".toCharArray(),"test",24)}.isFailure)
  }finally{pass.fill('\u0000');dir.deleteRecursively()}
 }
}
