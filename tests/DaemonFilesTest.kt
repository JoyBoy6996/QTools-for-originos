package com.qtools.originos
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DaemonFilesTest{
 // Android's compile classpath does not expose the Java 11 Files string helpers.
 private fun readUtf8(path:Path):String=String(Files.readAllBytes(path),Charsets.UTF_8)
 private fun writeUtf8(path:Path,value:String):Path=Files.write(path,value.toByteArray(Charsets.UTF_8))
 private fun fixture(work:(DaemonFiles,Path,Path)->Unit){
  val root=Files.createTempDirectory("qtools-file-test").toRealPath()
  val internal=Files.createDirectory(root.resolve("shared"));val temp=Files.createDirectory(root.resolve("temp"))
  try{DaemonFiles(FileManagerPolicy.Scope(internal.toString(),temp.toString(),emptyList()),stopApp={}).use{work(it,internal,temp)}}finally{root.toFile().deleteRecursively()}
 }
 private fun call(engine:DaemonFiles,op:String,vararg args:Pair<String,Any>):JSONObject{
  val data=JSONObject();args.forEach{(k,v)->data.put(k,v)}
  return JSONObject(engine.dispatch("file."+op,data))
 }
 private fun job(e:DaemonFiles,kind:String,paths:List<Path>,dest:Path?=null,consent:Boolean=false):JSONObject{
  val j=call(e,"enqueue","kind" to kind,"sources" to JSONArray(paths.map{it.toString()}),"dest" to (dest?.toString()?:""),"consent" to consent)
  return wait(e,j.getString("id"))
 }
 private fun wait(e:DaemonFiles,id:String):JSONObject{
  repeat(300){
   val all=JSONArray(e.dispatch("file.jobs",JSONObject()))
   val j=(0 until all.length()).map{all.getJSONObject(it)}.single{it.getString("id")==id}
   if(j.getString("state") !in setOf("queued","running"))return j
   Thread.sleep(20)
  }
  error("Transfer timed out")
 }
 @Test fun createRenameTextAndVerifiedCopy(){
  fixture{e,root,_->
   val a=call(e,"create","path" to root.toString(),"name" to "a.txt","folder" to false)
   val file=root.resolve("a.txt")
   val before=call(e,"text","path" to file.toString())
   call(e,"save","path" to file.toString(),"text" to "hello","fingerprint" to before.getString("fingerprint"))
   assertEquals("hello",readUtf8(file))
   assertTrue(runCatching{call(e,"save","path" to file.toString(),"text" to "bad","fingerprint" to before.getString("fingerprint"))}.isFailure)
   call(e,"rename","path" to a.getString("path"),"name" to "b.txt")
   val b=root.resolve("b.txt");val dest=Files.createDirectory(root.resolve("target"))
   assertEquals("completed",job(e,"copy",listOf(b),dest).getString("state"))
   assertEquals("hello",readUtf8(dest.resolve("b.txt")))
   assertEquals("failed",job(e,"copy",listOf(b),dest).getString("state"))
   assertEquals("hello",readUtf8(b))
   val moving=writeUtf8(root.resolve("move.txt"),"move")
   assertEquals("completed",job(e,"move",listOf(moving),dest,true).getString("state"))
   assertFalse(Files.exists(moving));assertEquals("move",readUtf8(dest.resolve("move.txt")))
   val hash=job(e,"hash",listOf(b));assertEquals("completed",hash.getString("state"));assertTrue(hash.getString("message").contains("SHA-256"))
   val chunk=call(e,"chunk","path" to b.toString(),"offset" to 0L,"fingerprint" to "")
   assertArrayEquals("hello".toByteArray(),java.util.Base64.getDecoder().decode(chunk.getString("data")))
   assertTrue(runCatching{call(e,"chunk","path" to b.toString(),"offset" to 0L,"fingerprint" to "invalid")}.isFailure)
  }
 }
 @Test fun boundedSeekableReadsAndArchiveRestore(){
  fixture{e,root,_->
   val sample=writeUtf8(root.resolve("sample.txt"),"abcdefgh")
   val stat=call(e,"stat","path" to sample.toString())
   val mark=stat.getString("fingerprint")
   val chunk=call(e,"chunk","path" to sample.toString(),"offset" to 2L,"length" to 3,"fingerprint" to mark)
   assertArrayEquals("cde".toByteArray(),java.util.Base64.getDecoder().decode(chunk.getString("data")))
   assertTrue(runCatching{call(e,"chunk","path" to sample.toString(),"offset" to 0L,"length" to 1048577)}.isFailure)
   val pkg="com.example.game"
   val data=Files.createDirectories(root.resolve("Android/data/$pkg"))
   Files.createDirectories(root.resolve("Android/obb"))
   writeUtf8(data.resolve("save.txt"),"saved")
   val backup=call(e,"enqueue","kind" to "appBackup","sources" to JSONArray(listOf(root.toString())),"dest" to root.toString(),"packageName" to pkg,"consent" to true)
   val completed=wait(e,backup.getString("id"))
   assertEquals("completed",completed.getString("state"))
   val archive=java.nio.file.Paths.get(completed.getString("message").removePrefix("Backup: "))
   assertEquals(pkg,AppDataArchive.readManifest(archive.toFile()).packageName)
   writeUtf8(data.resolve("save.txt"),"newer")
   val mismatch=call(e,"enqueue","kind" to "appRestore","sources" to JSONArray(listOf(archive.toString())),"packageName" to "com.example.other","consent" to true)
   assertEquals("failed",wait(e,mismatch.getString("id")).getString("state"))
   val restore=call(e,"enqueue","kind" to "appRestore","sources" to JSONArray(listOf(archive.toString())),"packageName" to pkg,"consent" to true)
   val restored=wait(e,restore.getString("id"))
   assertEquals("completed",restored.getString("state"))
   assertEquals("saved",readUtf8(data.resolve("save.txt")))
   val old=data.resolveSibling(pkg+".qtools-restore-"+restore.getString("id"))
   assertEquals("newer",readUtf8(old.resolve("save.txt")))
  }
 }
 @Test fun safeZipExtractionAndSearch(){
  fixture{e,root,_->
   val source=Files.createDirectory(root.resolve("source"));writeUtf8(source.resolve("hello.txt"),"payload")
   val zipped=job(e,"zip",listOf(source),root);assertEquals("completed",zipped.getString("state"))
   val zip=java.nio.file.Paths.get(zipped.getString("message"))
   val extracted=job(e,"extract",listOf(zip),root);assertEquals("completed",extracted.getString("state"))
   assertEquals("payload",readUtf8(java.nio.file.Paths.get(extracted.getString("message")).resolve("source/hello.txt")))
   val evil=root.resolve("evil.zip")
   ZipOutputStream(Files.newOutputStream(evil)).use{z->z.putNextEntry(ZipEntry("../escape.txt"));z.write(byteArrayOf(1));z.closeEntry()}
   assertEquals("failed",job(e,"extract",listOf(evil),root).getString("state"));assertFalse(Files.exists(root.resolve("escape.txt")));assertFalse(Files.exists(root.resolve("evil-extracted")))
   val j=call(e,"enqueue","kind" to "search","sources" to JSONArray(listOf(root.toString())),"query" to "hello","category" to "All")
   assertEquals("completed",wait(e,j.getString("id")).getString("state"))
   assertTrue(call(e,"result","id" to j.getString("id")).getJSONArray("rows").length()>=1)
  }
 }
 @Test fun scopeSymlinkAndDeletionConsent(){
  fixture{e,root,temp->
   val secret=writeUtf8(temp.resolve("credential"),"private")
   assertTrue(runCatching{call(e,"text","path" to secret.toString())}.isFailure)
   val link=Files.createSymbolicLink(root.resolve("link"),secret)
   assertTrue(runCatching{call(e,"text","path" to link.toString())}.isFailure)
   assertTrue(runCatching{call(e,"create","path" to root.toString(),"name" to "../escape","folder" to false)}.isFailure)
   assertTrue(runCatching{call(e,"stat","path" to root.resolve(".qtools-transfer-secret").toString())}.isFailure)
   val file=writeUtf8(root.resolve("delete.txt"),"test")
   assertTrue(runCatching{job(e,"delete",listOf(file))}.isFailure);assertTrue(Files.exists(file))
   assertEquals("completed",job(e,"delete",listOf(file),consent=true).getString("state"));assertFalse(Files.exists(file))
   assertEquals("failed",job(e,"delete",listOf(root),consent=true).getString("state"));assertTrue(Files.exists(secret))
  }
 }
}
