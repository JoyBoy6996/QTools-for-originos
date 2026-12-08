package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.Reader
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/** Private state is outside the File Manager's temp scope. Shell UID is not a security sandbox. */
internal class HatchZipWorker(private val apk:String,private val state:File=File("/data/local/tmp/qtools-hatchzip-v1")){
 private val nofollow=LinkOption.NOFOLLOW_LINKS
 private fun directory(f:File,create:Boolean):File{
  if(!Files.exists(f.toPath(),nofollow)&&create)Files.createDirectory(f.toPath(),PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
  require(Files.isDirectory(f.toPath(),nofollow)&&!Files.isSymbolicLink(f.toPath())){"Archive state directory unavailable"}
  return f
 }
 private fun registry(create:Boolean):File?{
  if(!Files.exists(state.toPath(),nofollow)&&!create)return null
  directory(state,create)
  val tasks=File(state,"tasks")
  if(!Files.exists(tasks.toPath(),nofollow)&&!create)return null
  return directory(tasks,create)
 }
 fun recoveries():JSONArray{
  val dir=registry(false)?:return JSONArray()
  val entries=dir.listFiles()?:error("Cannot read archive recovery registry")
  require(entries.size<=256){"Archive recovery registry exceeds limit"}
  val rows=entries.filter{it.name.endsWith(".json")}.map{f->
   require(f.name.matches(Regex("[0-9a-f-]{36}\\.json"))&&Files.isRegularFile(f.toPath(),nofollow)&&f.length()<=1024*1024){"Invalid archive recovery record"}
   val v=JSONObject(f.readText(Charsets.UTF_8))
   require(v.getString("id")+".json"==f.name&&v.has("keep")&&v.get("keep") is Boolean){"Invalid archive recovery identity"}
   for(key in listOf("archive","primary","output")){
    val path=FileManagerPolicy.normalize(v.getString(key)).toString()
    require(FileManagerPolicy.within(path,FileManagerPolicy.INTERNAL)&&path!=FileManagerPolicy.INTERNAL){"Invalid recovery path"}
   }
   val parts=v.getJSONArray("parts");require(parts.length() in 1..128)
   for(i in 0 until parts.length()){val p=FileManagerPolicy.normalize(parts.getJSONObject(i).getString("path")).toString();require(FileManagerPolicy.within(p,FileManagerPolicy.INTERNAL)&&p!=FileManagerPolicy.INTERNAL){"Invalid volume path"}}
   v
  }
  return JSONArray(rows)
 }
 fun guard(paths:List<String>,except:String=""){
  if(paths.isEmpty())return
  val records=recoveries()
  for(i in 0 until records.length()){
   val r=records.getJSONObject(i);if(r.getString("id")==except)continue
   val reserved=mutableListOf(r.getString("archive"),r.getString("primary"),r.getString("output"))
   val parts=r.getJSONArray("parts")
   for(j in 0 until parts.length())reserved.add(parts.getJSONObject(j).getString("path"))
   val side=reserved.toList().flatMap{listOf(it+".hatchzip",it+".hatchzip-tail",it+".hatchzip-folders")}
   require(paths.none{raw->val path=FileManagerPolicy.normalize(raw).toString();(reserved+side).any{FileManagerPolicy.within(path,it)||FileManagerPolicy.within(it,path)}}){"Files are reserved by HatchZip recovery"}
  }
 }
 fun available():Boolean=runCatching{ZipFile(apk).use{z->(z.getEntry("assets/hatchzip/worker-arm64")?.size?:0L) in 1L..128L*1024*1024}}.getOrDefault(false)
 private fun line(reader:Reader):String?{
  val b=StringBuilder()
  while(true){val c=reader.read();if(c<0)return if(b.isEmpty())null else b.toString();if(c==10)return b.toString();require(b.length<1024*1024){"Oversized archive worker reply"};b.append(c.toChar())}
 }
 fun run(request:JSONObject,stop:()->Boolean,progress:(Long,Long,String)->Unit):JSONObject{
  require(available()){"HatchZip engine not included in this build"}
  require(!stop()){"Cancelled"}
  val source=request.getString("archive");val op=request.getString("operation")
  val target=request.optString("output")
  if(op in setOf("extract","resume","plan"))guard(listOf(source,target),if(op=="resume")request.optString("recoveryId") else "")
  require(!request.optBoolean("smart")||op!="extract"||request.optBoolean("consent")){"Confirm Smart Extract consumes the archive"}
  val tasks=registry(true)!!
  require(op=="resume"||(tasks.listFiles()?.size?:0)<256){"Archive recovery registry full"}
  for(name in listOf("outputs","engine.lock")){
   val f=File(state,name)
   require(!Files.isSymbolicLink(f.toPath())){"Unsafe archive state"}
  }
  require(!Files.isSymbolicLink(File(state,"tasks").toPath())){"Unsafe archive registry"}
  val binary=Files.createTempFile(state.toPath(),"worker-",".bin").toFile()
  try{
   ZipFile(apk).use{z->val e=z.getEntry("assets/hatchzip/worker-arm64")?:error("Missing HatchZip engine")
    z.getInputStream(e).use{src->binary.outputStream().use{dest->require(ApkArchivePolicy.copy(src,dest,128L*1024*1024,{})==e.size){"Invalid archive worker binary"}}}
   }
   Files.setPosixFilePermissions(binary.toPath(),PosixFilePermissions.fromString("rwx------"))
   val process=ProcessBuilder(binary.absolutePath,state.absolutePath).directory(state).redirectError(File("/dev/null")).start()
   val finished=AtomicBoolean(false);val stopped=AtomicBoolean(false)
   val watcher=Thread({
    try{while(!finished.get()){
     if(stop()&&stopped.compareAndSet(false,true)){runCatching{process.outputStream.close()};if(op in setOf("inspect","plan","test"))process.destroy();break}
     Thread.sleep(100)
    }}catch(_:InterruptedException){}
   },"hatchzip-stop").apply{isDaemon=true}
   try{
    val raw=request.toString().toByteArray(Charsets.UTF_8)
    require(raw.size<=60000){"Archive request too large"}
    process.outputStream.write(raw);process.outputStream.write(10);process.outputStream.flush()
    watcher.start()
    var result:JSONObject?=null;var error:String?=null
    process.inputStream.reader(Charsets.UTF_8).buffered().use{reader->
     while(true){val text=line(reader)?:break;val event=JSONObject(text)
      when(event.getString("type")){
       "progress"->progress(event.getLong("done"),event.getLong("total"),event.optString("stage").take(100))
       "result"->result=event.getJSONObject("data")
       "error"->error=event.optString("message").take(1000)
       else->throw IllegalArgumentException("Unexpected archive worker response")
      }
     }
    }
    val code=process.waitFor()
    if(error!=null)throw IllegalStateException(error)
    if(stopped.get()&&result==null)throw java.io.InterruptedIOException("Stopped; check Recovery")
    require(code==0&&result!=null){"Archive worker interrupted; check Recovery"}
    return checkNotNull(result)
   }finally{
    finished.set(true);watcher.interrupt();runCatching{process.outputStream.close()}
    if(process.isAlive){
     // Close stdin first, allowing an extraction to stop at a safe journal boundary.
     // Do not unlink the lock or force-kill an unknown process.
     if(op in setOf("inspect","plan","test"))process.destroy()
     else runCatching{process.waitFor(5,java.util.concurrent.TimeUnit.SECONDS)}
    }
   }
  }finally{binary.delete()}
 }
}
