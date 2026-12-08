package com.qtools.originos

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal class ApkWorkspace(context:Context,private val split:Boolean=false){
 private val root=File(context.noBackupFilesDir,if(split)"apk_set_editor_v1" else "apk_editor_v1").apply{mkdirs()}
 private val maxEdits=if(split)200 else MAX_EDITS
 companion object{
  const val MAX_PROJECTS=3
  const val MAX_EDITS=80
  const val MAX_JOURNAL=512*1024
  val ID=Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
 }
 fun dir(id:String):File{
  require(ID.matches(id)){"Invalid project ID"}
  return File(root,id).also{require(it.isDirectory&&it.canonicalFile.parentFile==root.canonicalFile){"Project unavailable"}}
 }
 fun original(d:File)=File(d,"original.apk")
 private fun journal(d:File)=AtomicFile(File(d,"journal.json"))
 fun state(d:File):JSONObject{
  val f=File(d,"journal.json");require(f.length()<=MAX_JOURNAL&&File(d,"journal.json.bak").length()<=MAX_JOURNAL){"Project journal exceeds limit"}
  val raw=journal(d).readFully();require(raw.size<=MAX_JOURNAL){"Project journal exceeds limit"}
  return JSONObject(String(raw,Charsets.UTF_8)).also{val n=it.getJSONArray("edits").length();require(n<=maxEdits&&it.getInt("cursor") in 0..n)}
 }
 fun save(d:File,s:JSONObject){
  val bytes=s.toString().toByteArray(Charsets.UTF_8);require(bytes.size<=MAX_JOURNAL){"Edit history exceeds limit"}
  val file=journal(d);val out=file.startWrite()
  try{out.write(bytes);file.finishWrite(out)}catch(e:Throwable){file.failWrite(out);throw e}
 }
 fun list():JSONArray{
  val out=JSONArray()
  root.listFiles()?.filter{it.isDirectory&&ID.matches(it.name)}?.sortedByDescending{it.lastModified()}?.forEach{d->
   try{val s=state(d);out.put(JSONObject().put("id",d.name).put("label",s.getString("label")).put("packageName",s.getString("packageName")).put("bytes",if(split)s.getLong("bytes")else original(d).length()).put("modules",if(split)s.getJSONArray("parts").length()else 1).put("cursor",s.getInt("cursor")))}catch(_:Exception){
    // Keep damaged journals visible, so their occupied project slot can be released.
    val originals=d.listFiles()?.filter{it.isFile&&(if(split)it.name.matches(Regex("part-[0-9]+\\.apk"))else it.name=="original.apk")}.orEmpty()
    out.put(JSONObject().put("id",d.name).put("label","Damaged project").put("packageName","Journal unreadable · delete or reimport").put("bytes",originals.sumOf{it.length()}).put("modules",originals.size).put("cursor",0))
   }
  }
  return out
 }
 fun cleanup(){
  root.listFiles()?.filter{it.isDirectory&&ID.matches(it.name)}?.forEach{d->
   if(!File(d,"journal.json").exists()&&!File(d,"journal.json.bak").exists())d.deleteRecursively()
   else{
    d.listFiles()?.filter{it.name.startsWith("build-")||it.name.startsWith("sign-")}?.forEach{it.deleteRecursively()}
    if(split){
     val marker=File(d,"output.json")
     val keep=runCatching{if(marker.length()>128*1024)null else JSONObject(String(AtomicFile(marker).readFully(),Charsets.UTF_8)).getString("id").takeIf{ID.matches(it)}}.getOrNull()
     d.listFiles()?.filter{it.name.startsWith("output-")&&it.name!="output-"+keep}?.forEach{it.deleteRecursively()}
    }
    runCatching{cleanBlobs(d,state(d))}
   }
  }
 }
 fun create():File{
  cleanup()
  require((root.listFiles()?.count{it.isDirectory&&ID.matches(it.name)}?:0)<MAX_PROJECTS){"Delete an old project before importing another"}
  require(root.usableSpace>64*ApkArchivePolicy.MIB){"Not enough free storage"}
  return File(root,UUID.randomUUID().toString()).also{check(it.mkdir())}
 }
 fun active(s:JSONObject):List<JSONObject>{val arr=s.getJSONArray("edits");return (0 until s.getInt("cursor")).map{arr.getJSONObject(it)}}
 fun append(s:JSONObject,e:JSONObject):JSONObject{
  val cursor=s.getInt("cursor");require(cursor<maxEdits){"Edit limit reached"}
  val next=JSONObject(s.toString());val arr=JSONArray();active(s).forEach{arr.put(it)};arr.put(e)
  return next.put("edits",arr).put("cursor",cursor+1)
 }
 fun blob(d:File,id:String):File{require(ID.matches(id));return File(d,"blob-"+id).also{check(it.canonicalFile.parentFile==d.canonicalFile)}}
 fun cleanBlobs(d:File,s:JSONObject){
  val arr=s.getJSONArray("edits");val keep=(0 until arr.length()).map{arr.getJSONObject(it).optString("blob")}.toSet()
  d.listFiles()?.filter{it.name.startsWith("blob-")&&it.name.removePrefix("blob-") !in keep}?.forEach{it.delete()}
 }
 fun reserveBlob(d:File):Pair<String,File>{
  val used=d.listFiles()?.filter{it.name.startsWith("blob-")}?.sumOf{it.length()}?:0L
  require(used+ApkArchivePolicy.MAX_BLOB<=64*ApkArchivePolicy.MIB){"Attachment quota reached"}
  val id=UUID.randomUUID().toString();return id to blob(d,id)
 }
}
