package com.qtools.originos

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class ApkSetPipelineTest{
 private fun fixture(file:File,split:String?,version:Int=7){
  val a=ApkModule();a.setLoadDefaultFramework(false)
  try{
   val m=AndroidManifestBlock();a.setManifest(m);m.setPackageName("com.example.setfixture");m.setVersionCode(version);m.setMinSdkVersion(24);m.setTargetSdkVersion(28)
   if(split==null){m.setApplicationLabel("Set fixture");m.getOrCreateMainActivity("com.example.setfixture.MainActivity")}
   else{m.setSplit(split,true);m.getOrCreateApplicationElement();if(split=="feature.camera"){m.getOrCreateActivity("com.example.setfixture.CameraActivity",false);m.addUsesPermission("android.permission.CAMERA")}}
   ApkEditorEngine.write(a,file)
  }finally{a.close()}
 }
 @Test fun splitMetadataAndSigning(){
  val dir=kotlin.io.path.createTempDirectory("apk-set-sign").toFile();val pass="test-only-password".toCharArray()
  try{
   val b=File(dir,"base.apk");val c=File(dir,"config.apk");fixture(b,null);fixture(c,"config.en")
   val meta=ApkSetValidator.inspect(listOf(c,b),aligned=true,verify=false)
   assertEquals("",meta.base.name);assertEquals(listOf("","config.en"),meta.parts.map{it.name})
   val wrong=File(dir,"wrong.apk");fixture(wrong,"config.xx",8)
   assertTrue(runCatching{ApkSetValidator.inspect(listOf(b,wrong),verify=false)}.isFailure)
   val key=File(dir,"test.p12");val keytool=File(System.getProperty("java.home"),"bin/keytool")
   val proc=ProcessBuilder(keytool.absolutePath,"-genkeypair","-alias","test","-keyalg","RSA","-keysize","2048","-validity","365","-dname","CN=QTools Set Test","-storetype","PKCS12","-keystore",key.absolutePath,"-storepass",String(pass),"-keypass",String(pass),"-noprompt").redirectErrorStream(true).redirectOutput(File(dir,"keytool.log")).start()
   try{assertTrue(proc.waitFor(30,TimeUnit.SECONDS));assertEquals(0,proc.exitValue())}finally{proc.destroyForcibly()}
   val signed=listOf(b,c).mapIndexed{i,f->File(dir,"signed-$i.apk").also{ApkSigningEngine.sign(f,it,key.inputStream(),pass,"test",24,true)}}
   val result=ApkSetValidator.inspect(signed,aligned=true)
   assertEquals(2,result.parts.size);assertTrue(result.signer.isNotBlank())
   val merged=File(dir,"merged.apk")
   ApkMergeEngine.merge(listOf(b,c),merged)
   ApkEditorEngine.open(merged){a->assertEquals("com.example.setfixture",ApkEditorEngine.info(a).getString("packageName"))}
   assertEquals("",ApkSetValidator.metadata(merged).name)
   val feature=File(dir,"feature.apk");fixture(feature,"feature.camera")
   val featureMerged=File(dir,"feature-merged.apk");ApkMergeEngine.merge(listOf(c,feature,b),featureMerged)
   ApkEditorEngine.open(featureMerged){a->assertNotNull(a.getAndroidManifest().getActivity("com.example.setfixture.CameraActivity",false));assertTrue(a.getAndroidManifest().getUsesPermissions().contains("android.permission.CAMERA"))}
  }finally{pass.fill('\u0000');dir.deleteRecursively()}
 }
}
