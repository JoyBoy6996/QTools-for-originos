package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkSetImporterTest{
 @Test fun preservesExpansionFilesAndIgnoresMetadata(){
  val dir=kotlin.io.path.createTempDirectory("apk-set").toFile()
  try{
   val zip=File(dir,"set.xapk")
   ZipOutputStream(zip.outputStream()).use{out->for(n in listOf("nested/base.apk","Android/obb/com.example/main.obb","manifest.json")){out.putNextEntry(ZipEntry(n));out.write(byteArrayOf(1,2,3));out.closeEntry()}}
   val result=ApkSetImporter.unpack(zip,dir){}
   assertEquals(listOf("part-0.apk"),result.files.map{it.name})
   assertEquals(1,result.extras.length());assertEquals(1,result.ignored)
   assertArrayEquals(byteArrayOf(1,2,3),ApkSetImporter.extra(dir,0).readBytes())
  }finally{dir.deleteRecursively()}
 }
 @Test fun rejectsTraversalAndMissingApks(){
  val dir=kotlin.io.path.createTempDirectory("apk-set-bad").toFile()
  try{
   val zip=File(dir,"bad.zip")
   fun write(n:String){ZipOutputStream(zip.outputStream()).use{out->out.putNextEntry(ZipEntry(n));out.write(1);out.closeEntry()}}
   write("../base.apk");assertTrue(runCatching{ApkSetImporter.unpack(zip,dir){}}.isFailure)
   write("manifest.json");assertTrue(runCatching{ApkSetImporter.unpack(zip,dir){}}.isFailure)
  }finally{dir.deleteRecursively()}
 }
}
