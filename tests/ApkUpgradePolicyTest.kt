package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkUpgradePolicyTest{
 @Test fun packageBoundaryAndClasses(){
  val old="com.example.app";val new="com.example.app.clone"
  assertEquals(new+".provider",ApkRenamePolicy.owned(old+".provider",old,new))
  assertEquals("com.example.app2.provider",ApkRenamePolicy.owned("com.example.app2.provider",old,new))
  assertEquals(old+".Activity",ApkRenamePolicy.className(".Activity",old))
  assertEquals(old+".Activity",ApkRenamePolicy.className("Activity",old))
  assertEquals("other.Activity",ApkRenamePolicy.className("other.Activity",old))
  assertEquals(new+".files;fixed.authority",ApkRenamePolicy.authorities(old+".files;fixed.authority",old,new).first)
  assertEquals(listOf("fixed.authority"),ApkRenamePolicy.authorities(old+".files;fixed.authority",old,new).second)
  assertTrue(runCatching{ApkRenamePolicy.authorities(old+".files;com.example.other.files",old,"com.example.other")}.isFailure)
  assertTrue(runCatching{ApkRenamePolicy.authorities("foo;;bar",old,new)}.isFailure)
 }
 @Test fun recoveryOnlyFreshValidSession(){
  val id="12345678-1234-1234-1234-123456789abc"
  assertTrue(MonitorRecovery.fresh(id,1000,16000));assertFalse(MonitorRecovery.fresh(id,1000,16001))
  assertFalse(MonitorRecovery.fresh(id,2000,1000));assertFalse(MonitorRecovery.fresh("",1000,1001));assertFalse(MonitorRecovery.fresh(id,-1,0))
 }
 @Test fun referenceScanCrossesBufferBoundary(){
  val f=File.createTempFile("apk-refs",".apk")
  try{
   ZipOutputStream(f.outputStream()).use{z->
    z.putNextEntry(ZipEntry("classes.dex"));z.write(ByteArray(65530));z.write("com.example.app.provider".toByteArray());z.closeEntry()
    z.putNextEntry(ZipEntry("assets/test.txt"));z.write("not-code".toByteArray());z.closeEntry()
   }
   val report=ApkReferenceScanner.scan(listOf(f),listOf("com.example.app","com.example.app.provider","not-code")){}
   assertEquals(2,report.hits.size);assertFalse(report.truncated)
  }finally{f.delete()}
 }
 private fun dex():ByteArray{
  val desc="Lcom/example/A;".toByteArray(Charsets.US_ASCII);val bytes=ByteArray(152+desc.size+2)
  val b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
  "dex\n035\u0000".toByteArray(Charsets.US_ASCII).copyInto(bytes)
  b.putInt(32,bytes.size);b.putInt(36,112);b.putInt(40,0x12345678)
  b.putInt(56,1);b.putInt(60,112);b.putInt(64,1);b.putInt(68,116);b.putInt(96,1);b.putInt(100,120)
  b.putInt(112,152);b.putInt(116,0);b.putInt(120,0)
  bytes[152]=desc.size.toByte();desc.copyInto(bytes,153);return bytes
 }
 @Test fun dexClassIndexAndDuplicates(){
  val dir=kotlin.io.path.createTempDirectory("dex-index").toFile()
  try{
   val raw=File(dir,"a.dex");raw.writeBytes(dex());val names=mutableListOf<String>()
   ApkDexInspector.classes(raw,{},names::add);assertEquals(listOf("Lcom/example/A;"),names)
   fun apk(name:String):File=File(dir,name).also{f->ZipOutputStream(f.outputStream()).use{z->z.putNextEntry(ZipEntry("classes.dex"));z.write(dex());z.closeEntry()}}
   val a=apk("a.apk");val b=apk("b.apk")
   ApkDexInspector.unique(listOf(a),dir){}
   assertTrue(runCatching{ApkDexInspector.unique(listOf(a,b),dir){}}.isFailure)
   raw.writeBytes(byteArrayOf(1,2,3));assertTrue(runCatching{ApkDexInspector.classes(raw,{}){}}.isFailure)
  }finally{dir.deleteRecursively()}
 }
}
