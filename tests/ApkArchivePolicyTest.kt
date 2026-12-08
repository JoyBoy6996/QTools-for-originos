package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkArchivePolicyTest{
 @Test fun pathsAndScope(){
  for(p in listOf("../x","a/../x","/x","a\\b","a//b","a/./b","C:/x","a\u0000b"))assertFalse(p,ApkArchivePolicy.path(p))
  assertTrue(ApkArchivePolicy.path("res/drawable/icon.png"))
  assertFalse(ApkArchivePolicy.asset("classes.dex"));assertFalse(ApkArchivePolicy.asset("assets/program.dex"))
  assertFalse(ApkArchivePolicy.image("res/drawable/icon.9.png"));assertTrue(ApkArchivePolicy.asset("assets/config.json"))
  assertTrue(ApkArchivePolicy.signature("META-INF/CERT.RSA"));assertFalse(ApkArchivePolicy.signature("META-INF/services/example"))
 }
 @Test fun copyQuota(){
  val b=ByteArray(30);assertEquals(30L,ApkArchivePolicy.copy(ByteArrayInputStream(b),ByteArrayOutputStream(),30))
  assertTrue(runCatching{ApkArchivePolicy.copy(ByteArrayInputStream(b),ByteArrayOutputStream(),29)}.isFailure)
  assertTrue(runCatching{ApkArchivePolicy.copy(ByteArrayInputStream(b),ByteArrayOutputStream(),30){error("cancel")}}.isFailure)
 }
 private fun zip(vararg names:String):File{
  val f=File.createTempFile("apk-policy",".apk")
  ZipOutputStream(f.outputStream()).use{out->for(n in names){out.putNextEntry(ZipEntry(n));out.write(byteArrayOf(1,2,3));out.closeEntry()}}
  return f
 }
 @Test fun validatesBoundedArchives(){
  val good=zip("AndroidManifest.xml","assets/test.json");val bad=zip("AndroidManifest.xml","../escape");val absent=zip("other.txt")
  try{ApkArchivePolicy.validate(good);assertTrue(runCatching{ApkArchivePolicy.validate(bad)}.isFailure);assertTrue(runCatching{ApkArchivePolicy.validate(absent)}.isFailure)}
  finally{good.delete();bad.delete();absent.delete()}
 }
 @Test fun rejectsFileDirectoryCollisionAndFakeManifest(){
  val conflict=zip("AndroidManifest.xml","assets/file","assets/file/child")
  val manifest=File.createTempFile("apk-directory",".apk")
  try{
   ZipOutputStream(manifest.outputStream()).use{out->out.putNextEntry(ZipEntry("AndroidManifest.xml/"));out.closeEntry()}
   assertTrue(runCatching{ApkArchivePolicy.validate(conflict)}.isFailure)
   assertTrue(runCatching{ApkArchivePolicy.validate(manifest)}.isFailure)
  }finally{conflict.delete();manifest.delete()}
 }
 @Test fun zeroReadStreamMakesProgressAndChecksQuota(){
  val src=object:java.io.InputStream(){
   private val input=ByteArrayInputStream(byteArrayOf(1,2,3))
   override fun read()=input.read()
   override fun read(b:ByteArray,off:Int,len:Int)=0
  }
  val out=ByteArrayOutputStream()
  assertEquals(3L,ApkArchivePolicy.copy(src,out,3))
  assertArrayEquals(byteArrayOf(1,2,3),out.toByteArray())
  assertTrue(runCatching{ApkArchivePolicy.copy(ByteArrayInputStream(byteArrayOf()),out,-1)}.isFailure)
 }
 @Test fun cancellationDuringCentralDirectoryValidation(){
  val f=zip("AndroidManifest.xml","assets/test.json")
  try{assertTrue(runCatching{ApkArchivePolicy.structure(f,cancel={error("cancel")})}.isFailure)}
  finally{f.delete()}
 }
 @Test fun corruptLocalHeaderAndTruncation(){
  val original=zip("AndroidManifest.xml","classes.dex")
  val bad=File.createTempFile("apk-header",".apk")
  try{
   val bytes=original.readBytes();bytes[30]='X'.code.toByte();bad.writeBytes(bytes)
   assertTrue(runCatching{ApkArchivePolicy.validate(bad)}.isFailure)
   bad.writeBytes(original.readBytes().dropLast(10).toByteArray())
   assertTrue(runCatching{ApkArchivePolicy.validate(bad)}.isFailure)
  }finally{original.delete();bad.delete()}
 }
 @Test fun storedCrcAndCodeHashes(){
  fun make(payload:ByteArray):File{
   val f=File.createTempFile("apk-stored",".apk")
   ZipOutputStream(f.outputStream()).use{out->
    for((name,data) in listOf("AndroidManifest.xml" to byteArrayOf(1,2,3),"classes.dex" to payload)){
     val e=ZipEntry(name);e.method=0;e.size=data.size.toLong();e.crc=java.util.zip.CRC32().apply{update(data)}.value
     out.putNextEntry(e);out.write(data);out.closeEntry()
    }
   }
   return f
  }
  val original=make(byteArrayOf(1,2,3));val other=make(byteArrayOf(1,2,4))
  try{
   ApkArchivePolicy.validate(original);assertNotEquals(ApkArchivePolicy.codeHashes(original),ApkArchivePolicy.codeHashes(other))
   val data=original.readBytes();val offset=30+"AndroidManifest.xml".length;data[offset]=(data[offset].toInt() xor 1).toByte();original.writeBytes(data)
   assertTrue(runCatching{ApkArchivePolicy.validate(original)}.isFailure)
  }finally{original.delete();other.delete()}
 }
}
