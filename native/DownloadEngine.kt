package com.qtools.originos

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal class DownloadEngine private constructor(private val context:Context) {
 companion object {
  @Volatile private var instance:DownloadEngine?=null
  fun get(c:Context)=instance?:synchronized(this){instance?:DownloadEngine(c.applicationContext).also{instance=it}}
 }
 private val root=File(context.filesDir,"downloads").apply{mkdirs()}
 private val tasks=linkedMapOf<String,JSONObject>()
 private val running=ConcurrentHashMap<String,AtomicBoolean>()
 private val jobs=Executors.newFixedThreadPool(3)
 private val partsPool=Executors.newFixedThreadPool(32)
 private data class Sample(val done:Long,val at:Long,val speed:Long)
 private val samples=mutableMapOf<String,Sample>()
 private val prefs=context.getSharedPreferences("download_settings",Context.MODE_PRIVATE)
 init {
  root.listFiles()?.filter{it.isDirectory}?.forEach{dir->
   runCatching{
    val j=JSONObject(AtomicFile(File(dir,"task.json")).readFully().toString(Charsets.UTF_8))
    if(j.optString("id")==dir.name && UUID.fromString(dir.name).toString()==dir.name){
     if(j.optString("state") in listOf("connecting","downloading","verifying","publishing","pausing","cancelling")){
      if(j.optString("state")=="cancelling"){dir.deleteRecursively();return@forEach}
      val pending=j.optString("pending")
      if(pending.isNotEmpty()){
       val uri=Uri.parse(pending)
       val published=runCatching{context.contentResolver.query(uri,arrayOf(MediaStore.MediaColumns.IS_PENDING),null,null,null)?.use{it.moveToFirst()&&it.getInt(0)==0}?:false}.getOrDefault(false)
       if(published){j.put("uri",pending).put("state","completed");clearParts(dir)}
       else {runCatching{context.contentResolver.delete(uri,null,null)};j.put("state","paused")}
       j.remove("pending")
      }else j.put("state","paused")
     }
     tasks[dir.name]=j;save(j)
    }
   }
  }
 }
 private fun dir(id:String)=File(root,id)
 private fun part(id:String,i:Int)=File(dir(id),"part-$i")
 @Synchronized private fun save(j:JSONObject){
  val f=AtomicFile(File(dir(j.getString("id")).apply{mkdirs()},"task.json"))
  val out=f.startWrite()
  try{out.write(j.toString().toByteArray(Charsets.UTF_8));f.finishWrite(out)}catch(e:Exception){f.failWrite(out);throw e}
 }
 @Synchronized private fun state(j:JSONObject,value:String,message:String=""){j.put("state",value).put("error",message);save(j)}
 @Synchronized fun add(url:String,name:String,connections:Int,wifi:Boolean,checksum:String,queued:Boolean):String{
  val link=DownloadPolicy.url(url)
  require(connections==0||connections in 1..32)
  val hash=checksum.trim().lowercase()
  require(hash.isEmpty()||hash.matches(Regex("[0-9a-f]{64}"))||hash.matches(Regex("[0-9a-f]{32}"))){"Enter a SHA-256 or MD5 checksum"}
  require(tasks.values.none{it.optString("url")==link&&it.optString("state") !in listOf("completed","cancelled","failed")}){"This link is already in the queue"}
  val id=UUID.randomUUID().toString()
  val j=JSONObject().put("id",id).put("url",link).put("name",if(name.isBlank())"" else DownloadPolicy.name(name))
   .put("connections",connections).put("wifi",wifi).put("checksum",hash).put("size",-1L).put("state","queued").put("created",System.currentTimeMillis())
  save(j);tasks[id]=j;return id
 }
 @Synchronized fun settings():String=JSONObject().put("concurrent",prefs.getInt("concurrent",3)).put("limit",prefs.getLong("limit",0)).put("retries",prefs.getInt("retries",5)).toString()
 @Synchronized fun configure(concurrent:Int,limit:Long,retries:Int){
  require(concurrent in 1..3&&limit in 0..1000000000L&&retries in 0..10)
  prefs.edit().putInt("concurrent",concurrent).putLong("limit",limit).putInt("retries",retries).apply()
 }
 @Synchronized fun action(id:String,action:String,value:String=""){
  val j=tasks[id]?:error("Download not found")
  val current=j.optString("state")
  when(action){
   "pause"->{if(current in listOf("queued","waiting","connecting","downloading","verifying")){if(running.containsKey(id)){state(j,"pausing");running[id]?.set(true)}else state(j,"paused")}}
   "resume"->{if(!running.containsKey(id)&&current in listOf("paused","failed","waiting","queued"))state(j,"queued")}
   "cancel"->{if(current!="completed"&&current!="publishing"){if(running.containsKey(id)){state(j,"cancelling");running[id]?.set(true)}else{clearParts(dir(id));state(j,"cancelled")}}}
   "restart"->{require(!running.containsKey(id)&&current!="completed");clearParts(dir(id));j.remove("validator");j.remove("ranges");state(j,"queued")}
   "url"->{require(!running.containsKey(id)&&current in listOf("paused","failed","waiting"));j.put("url",DownloadPolicy.url(value));save(j)}
   "rename"->{require(!running.containsKey(id)&&current!="completed");j.put("name",DownloadPolicy.name(value));save(j)}
   "delete"->{require(!running.containsKey(id));if(current=="completed"){val uri=j.optString("uri");if(uri.isNotEmpty())context.contentResolver.delete(Uri.parse(uri),null,null)};require(dir(id).deleteRecursively());tasks.remove(id);samples.remove(id)}
   "priority"->{j.put("priority",value=="high");save(j)}
   else->error("Unknown action")
  }
 }
 @Synchronized fun getUri(id:String):String=tasks[id]?.optString("uri").orEmpty()
 @Synchronized fun getUrl(id:String):String=tasks[id]?.optString("url").orEmpty()
 @Synchronized fun all(command:String){tasks.keys.toList().forEach{action(it,command)}}
 @Synchronized fun stopActive(){running.keys.toList().forEach{action(it,"pause")}}
 @Synchronized private fun networkAllowed(id:String)=connected(tasks[id]?.optBoolean("wifi")==true)
 private fun connected(wifi:Boolean):Boolean{
  val cm=context.getSystemService(ConnectivityManager::class.java)
  val caps=cm.getNetworkCapabilities(cm.activeNetwork)?:return false
  return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&(!wifi||caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
 }
 @Synchronized fun tick():Boolean{
  for(j in tasks.values.sortedByDescending{it.optBoolean("priority")}){
   if(running.size>=prefs.getInt("concurrent",3))break
   val id=j.getString("id")
   if(j.optString("state") !in listOf("queued","waiting")||running.containsKey(id))continue
   if(!connected(j.optBoolean("wifi"))){if(j.optString("state")!="waiting")state(j,"waiting","Waiting for connection");continue}
   val stop=AtomicBoolean(false);running[id]=stop;state(j,"connecting");jobs.execute{run(j,stop)}
  }
  return running.isNotEmpty()||tasks.values.any{it.optString("state") in listOf("queued","waiting")}
 }
 @Synchronized fun snapshot():String{
  val now=android.os.SystemClock.elapsedRealtime()
  val arr=JSONArray()
  for((id,j) in tasks){
   val copy=JSONObject(j.toString());copy.remove("url");copy.remove("validator");copy.remove("source");copy.remove("pending");copy.remove("checksum")
   val ranges=j.optJSONArray("ranges")
   val rows=JSONArray();var done=0L
   if(j.optString("state")=="completed")done=j.optLong("size",0)
   else if(ranges!=null){for(i in 0 until ranges.length()){val r=ranges.getJSONArray(i);val size=r.getLong(1)-r.getLong(0)+1;val n=part(id,i).length().coerceAtMost(size.coerceAtLeast(0));done+=n;rows.put(JSONObject().put("done",n).put("size",size))}}
   else done=part(id,0).length()
   val prev=samples[id];val moving=j.optString("state")=="downloading"
   val speed=if(!moving||prev==null)0L else if(now-prev.at<750)prev.speed else ((done-prev.done).coerceAtLeast(0)*1000.0/(now-prev.at)).toLong()
   if(prev==null||!moving||now-prev.at>=750)samples[id]=Sample(done,now,speed)
   copy.put("done",done).put("speed",speed).put("segments",rows);arr.put(copy)
  }
  return arr.toString()
 }
 private class HttpFailure(val code:Int):IOException("HTTP $code")
 private class RangeRejected:IOException("Server rejected byte-range requests")
 private class Changed:IOException("Remote file changed; restart to download the new version")
 private class ResumeUnavailable:IOException("Server no longer supports resume; restart to download again")
 private class Stopped:IOException("Stopped")
 private fun check(stop:AtomicBoolean){if(stop.get()||Thread.currentThread().isInterrupted)throw Stopped()}
 private fun request(link:String,range:String?,validator:String?=null):HttpURLConnection{
  var current=URL(link)
  repeat(8){
   val c=current.openConnection() as HttpURLConnection
   c.instanceFollowRedirects=false;c.connectTimeout=15000;c.readTimeout=15000
   c.setRequestProperty("Accept-Encoding","identity")
   if(range!=null)c.setRequestProperty("Range",range)
   if(range!=null&&!validator.isNullOrEmpty())c.setRequestProperty("If-Range",validator)
   try{
    val code=c.responseCode
    if(code in listOf(301,302,303,307,308)){
     val next=URL(current,c.getHeaderField("Location")?:throw IOException("Invalid redirect"))
     require(current.protocol!="https"||next.protocol=="https"){"Insecure redirect blocked"}
     current=URL(DownloadPolicy.url(next.toString()));c.disconnect()
    }else return c
   }catch(e:Exception){c.disconnect();throw e}
  }
  throw IOException("Too many redirects")
 }
 private data class Meta(val size:Long,val range:Boolean,val validator:String,val name:String,val mime:String,val source:String)
 private fun probe(link:String):Meta{
  val c=request(link,"bytes=0-0")
  try{
   val code=c.responseCode
   val r=DownloadPolicy.range(c.getHeaderField("Content-Range"))
   if(code!=200&&code!=206&&!(code==416&&c.getHeaderField("Content-Range")=="bytes */0"))throw HttpFailure(code)
   if(code==206&&(r==null||r.first!=0L||r.last!=0L))throw RangeRejected()
   val size=if(code==206)r!!.total else if(code==416)0L else c.contentLengthLong
   val validator=DownloadPolicy.validator(c.getHeaderField("ETag"),c.getHeaderField("Last-Modified"))
   val filename=runCatching{android.webkit.URLUtil.guessFileName(c.url.toString(),c.getHeaderField("Content-Disposition"),c.contentType)}.getOrDefault("download")
   val mime=c.contentType?.substringBefore(';')?.trim().orEmpty()
   require(c.getHeaderField("Content-Encoding").orEmpty().let{it.isEmpty()||it.equals("identity",true)}){"Unexpected compressed response"}
   return Meta(size,code==206&&validator.isNotEmpty(),validator,DownloadPolicy.name(filename),mime,c.url.toString())
  }finally{c.disconnect()}
 }
 private fun clearParts(dir:File){dir.listFiles()?.filter{it.name.startsWith("part-")}?.forEach{require(it.delete()){"Could not remove partial file"}}}
 private fun retry(stop:AtomicBoolean,action:()->Unit){
  var attempt=0
  while(true){check(stop);try{action();return}catch(e:Exception){
   if(e is Stopped||e is Changed||e is RangeRejected||e is SecurityException||e is javax.net.ssl.SSLException||e is IllegalArgumentException||e is HttpFailure&&!DownloadPolicy.transient(e.code)||attempt>=prefs.getInt("retries",5))throw e
   attempt++;val end=android.os.SystemClock.elapsedRealtime()+minOf(30000L,1000L*(1L shl minOf(attempt,5)))
   while(android.os.SystemClock.elapsedRealtime()<end){check(stop);Thread.sleep(200)}
  }}
 }
 private var nextByteTime=0L
 private fun throttle(n:Int,stop:AtomicBoolean){
  val limit=prefs.getLong("limit",0)
  if(limit<=0)return
  val deadline=synchronized(this){val now=System.nanoTime();nextByteTime=maxOf(now,nextByteTime)+n*1000000000L/limit;nextByteTime}
  while(System.nanoTime()<deadline){check(stop);Thread.sleep(minOf(100L,maxOf(1L,(deadline-System.nanoTime())/1000000)))}
 }
 private fun transfer(id:String,index:Int,range:DownloadPolicy.Part?,meta:Meta,link:String,stop:AtomicBoolean){
  val file=part(id,index)
  retry(stop){
   val existing=if(range!=null)file.length() else 0L
   if(range!=null&&existing==range.length)return@retry
   if(range!=null&&existing>range.length)throw Changed()
   val start=range?.let{it.start+existing}
   val c=request(link,range?.let{"bytes=$start-${it.end}"},meta.validator)
   try{
    val code=c.responseCode
    if(range!=null&&code==200)throw RangeRejected()
    if(range!=null&&code==416)throw Changed()
    if(code!=(if(range==null)200 else 206))throw HttpFailure(code)
    if(c.url.toString()!=meta.source)throw Changed()
    val mark=DownloadPolicy.validator(c.getHeaderField("ETag"),c.getHeaderField("Last-Modified"))
    if(meta.validator.isNotEmpty()&&mark!=meta.validator)throw Changed()
    if(!c.getHeaderField("Content-Encoding").orEmpty().let{it.isEmpty()||it.equals("identity",true)})throw Changed()
    if(range!=null&&DownloadPolicy.range(c.getHeaderField("Content-Range"))!=DownloadPolicy.Range(start!!,range.end,meta.size))throw RangeRejected()
    if(range==null&&meta.size>=0L&&c.contentLengthLong>=0&&c.contentLengthLong!=meta.size)throw Changed()
    val expected=range?.let{it.length-existing}?:meta.size
    var got=0L
    c.inputStream.use{input->java.io.FileOutputStream(file,range!=null).use{out->
     val buffer=ByteArray(64*1024)
     while(true){check(stop);if(!networkAllowed(id))throw IOException("Network unavailable");val n=input.read(buffer);if(n<0)break
      if(expected>=0&&n>expected-got)throw Changed()
      throttle(n,stop);out.write(buffer,0,n);got+=n
     }
     out.fd.sync()
    }}
    if(expected>=0&&got!=expected)throw IOException("Incomplete response")
   }finally{c.disconnect()}
  }
 }
 private fun run(j:JSONObject,stop:AtomicBoolean){
  val id=j.getString("id");val folder=dir(id)
  try{
   check(stop)
   val link=j.getString("url")
   var found:Meta?=null
   retry(stop){found=probe(link)}
   var meta=found!!
   val previous=j.optString("validator")
   val priorBytes=folder.listFiles()?.any{it.name.startsWith("part-")&&it.length()>0}==true
   if(priorBytes&&j.optJSONArray("ranges")!=null&&(previous!=meta.validator||previous.isEmpty()||j.optLong("size")!=meta.size||j.optString("source")!=meta.source&&!previous.startsWith("\"")))throw Changed()
   if(priorBytes&&j.optJSONArray("ranges")!=null&&!meta.range)throw ResumeUnavailable()
   if(!meta.range||!priorBytes)clearParts(folder)
   var ranges=if(meta.range&&meta.size>0){
    val old=j.optJSONArray("ranges")
    if(priorBytes&&old!=null)List(old.length()){i->old.getJSONArray(i).let{DownloadPolicy.Part(it.getLong(0),it.getLong(1))}}
    else DownloadPolicy.parts(meta.size,j.optInt("connections").takeIf{it>0}?:8)
   }else emptyList()
   synchronized(this){
    check(stop)
    j.put("size",meta.size).put("validator",meta.validator).put("source",meta.source).put("mime",meta.mime)
    if(j.optString("name").isEmpty())j.put("name",meta.name)
    j.put("resumable",meta.range)
    if(ranges.isNotEmpty())j.put("ranges",JSONArray().apply{ranges.forEach{put(JSONArray().put(it.start).put(it.end))}})else j.remove("ranges")
    state(j,"downloading")
   }
   val need=if(meta.size<0)0 else meta.size-(folder.listFiles()?.filter{it.name.startsWith("part-")}?.sumOf{it.length()}?:0L)
   require(need<=folder.usableSpace){"Not enough free storage"}
   if(ranges.isNotEmpty()){
    val futures=ranges.mapIndexed{i,r->partsPool.submit{transfer(id,i,r,meta,link,stop)}}
    var failure:Throwable?=null
    for(f in futures){try{f.get()}catch(e:Exception){if(failure==null)failure=e.cause?:e}}
    if(failure!=null){
     if(failure is RangeRejected&&!stop.get()){
      clearParts(folder);ranges=emptyList();meta=meta.copy(range=false)
      synchronized(this){j.remove("ranges");j.put("resumable",false);save(j)}
      transfer(id,0,null,meta,link,stop)
     }else throw failure
    }
   }else if(meta.size==0L)part(id,0).createNewFile() else transfer(id,0,null,meta,link,stop)
   check(stop)
   val files=if(ranges.isEmpty())listOf(part(id,0))else ranges.indices.map{part(id,it)}
   val size=files.sumOf{it.length()}
   if(meta.size>=0&&size!=meta.size)throw IOException("File size verification failed")
   synchronized(this){check(stop);j.put("size",size);state(j,"verifying")}
   val hash=j.optString("checksum")
   if(hash.isNotEmpty()){
    val digest=MessageDigest.getInstance(if(hash.length==32)"MD5" else "SHA-256")
    files.forEach{file->file.inputStream().use{input->val b=ByteArray(65536);while(true){check(stop);val n=input.read(b);if(n<0)break;digest.update(b,0,n)}}}
    require(digest.digest().joinToString(""){"%02x".format(it)}==hash){"Checksum mismatch; restart required"}
   }
   synchronized(this){check(stop);state(j,"publishing")}
   publish(j,files,stop)
   synchronized(this){state(j,"completed")}
   clearParts(folder)
  }catch(e:Throwable){
   synchronized(this){
    val current=j.optString("state")
    if(current=="completed"){}else if(current=="cancelling"){runCatching{clearParts(folder)};state(j,"cancelled")}
    else if(stop.get())state(j,"paused")
    else if(!connected(j.optBoolean("wifi")))state(j,"waiting","Waiting for connection")
    else state(j,"failed",when(e){is HttpFailure,is Changed,is RangeRejected,is ResumeUnavailable,is IllegalArgumentException->e.message.orEmpty();is javax.net.ssl.SSLException->"TLS verification failed";else->"Download interrupted; retry or check storage"})
   }
  }finally{synchronized(this){running.remove(id)}}
 }
 private fun publish(j:JSONObject,files:List<File>,stop:AtomicBoolean){
  require(Build.VERSION.SDK_INT>=29){"Public downloads require Android 10 or newer"}
  val resolver=context.contentResolver
  val collection=MediaStore.Downloads.EXTERNAL_CONTENT_URI
  val name=j.getString("name")
  val uri=resolver.insert(collection,ContentValues().apply{
   put(MediaStore.MediaColumns.DISPLAY_NAME,name);put(MediaStore.MediaColumns.MIME_TYPE,j.optString("mime").ifBlank{"application/octet-stream"})
   put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/QTools")
   put(MediaStore.MediaColumns.IS_PENDING,1)
  })?:error("Could not create download")
  try{
   synchronized(this){j.put("pending",uri.toString());save(j)}
   resolver.openOutputStream(uri,"w")!!.use{out->files.forEach{file->file.inputStream().use{input->
    val buf=ByteArray(65536);while(true){check(stop);val n=input.read(buf);if(n<0)break;out.write(buf,0,n)}
   }}}
   require(resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)==1){"Could not publish download"}
   synchronized(this){j.put("uri",uri.toString());state(j,"completed");j.remove("pending");save(j)}
  }catch(e:Throwable){if(j.optString("state")!="completed"){runCatching{resolver.delete(uri,null,null)};synchronized(this){j.remove("pending");save(j)}};throw e}
 }
}
