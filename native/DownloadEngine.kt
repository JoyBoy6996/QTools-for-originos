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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

internal class DownloadEngine private constructor(private val context:Context) {
 companion object {
  @Volatile private var instance:DownloadEngine?=null
  fun get(c:Context)=instance?:synchronized(this){instance?:DownloadEngine(c.applicationContext).also{instance=it}}
 }
 private val root=File(context.filesDir,"downloads").apply{mkdirs()}
 private val tasks=linkedMapOf<String,JSONObject>()
 private val browserSessions=ConcurrentHashMap<String,BrowserRequestSession>()
 private val running=ConcurrentHashMap<String,AtomicBoolean>()
 private val jobs=Executors.newFixedThreadPool(3)
 private val partsPool=Executors.newFixedThreadPool(32)
 private data class Sample(val done:Long,val at:Long,val speed:Long)
 private val samples=mutableMapOf<String,Sample>()
 private val history=mutableMapOf<String,ArrayDeque<Long>>()
 private val segmentSamples=mutableMapOf<String,MutableMap<Int,Sample>>()
 private val lastCheckpoint=mutableMapOf<String,Long>()
 private val started=mutableMapOf<String,Pair<Long,Long>>()
 private val localDeadline=mutableMapOf<String,Long>()
 private val storage=DownloadStorage(context)
 private val prefs=context.getSharedPreferences("download_settings",Context.MODE_PRIVATE)
 init {
  root.listFiles()?.filter{it.isDirectory}?.forEach{dir->
   runCatching{
    val j=JSONObject(AtomicFile(File(dir,"task.json")).readFully().toString(Charsets.UTF_8))
    if(j.optString("id")==dir.name && UUID.fromString(dir.name).toString()==dir.name){
     if(j.optString("state")=="cancelling"){clearParts(dir);j.put("state","cancelled")}
     else if(j.optString("state") in listOf("connecting","downloading","verifying","publishing","pausing")){
      // Keep the destination journal intact; recovery may need provider access and runs off the UI thread.
      j.put("state",if(prefs.getBoolean("autoResume",true)&&j.optString("state")!="pausing")"queued" else "paused")
     }
     if(j.opt("priority") is Boolean)j.put("priority",if(j.optBoolean("priority"))"high" else "normal")
     val priorHistory=j.optJSONArray("speedHistory");if(priorHistory!=null){val h=ArrayDeque<Long>();for(i in maxOf(0,priorHistory.length()-60) until priorHistory.length())h.addLast(priorHistory.optLong(i));history[dir.name]=h}
     if(j.optString("state")=="completed"){runCatching{clearParts(dir)};if(j.optString("uri").isNotEmpty()){j.remove("pending");j.remove("publishPhase");j.remove("publishName")}}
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
 @Synchronized fun add(url:String,name:String,connections:Int,wifi:Boolean,checksum:String,queued:Boolean,folder:String="",limit:Long=0,scheduledAt:Long=0,browser:BrowserSelection?=null):String{
  val link=DownloadPolicy.url(url)
  require(browser==null||browser.blobId==null&&browser.url==link){"Browser link changed; detect it again"}
  require(connections==0||connections in 1..32)
  require(limit in 0..1000000000L && scheduledAt>=0L){"Invalid download settings"}
  require(storage.folderValid(folder)){"Choose a writable download folder"}
  val hash=checksum.trim().lowercase()
  require(hash.isEmpty()||hash.matches(Regex("[0-9a-f]{64}"))||hash.matches(Regex("[0-9a-f]{32}"))){"Enter a SHA-256 or MD5 checksum"}
  require(tasks.values.none{it.optString("url")==link&&it.optString("state") !in listOf("completed","cancelled","failed")}){"This link is already in the queue"}
  val id=UUID.randomUUID().toString()
  val j=JSONObject().put("id",id).put("url",link).put("name",if(name.isBlank())"" else DownloadPolicy.name(name))
   .put("connections",connections).put("wifi",wifi).put("checksum",hash).put("size",-1L).put("state",if(scheduledAt>System.currentTimeMillis())"scheduled" else "queued").put("created",System.currentTimeMillis()).put("folder",folder).put("limit",limit).put("scheduledAt",scheduledAt).put("manualQueue",queued&&scheduledAt==0L).put("priority","normal").put("order",maxOf(System.currentTimeMillis(),(tasks.values.maxOfOrNull{it.optLong("order",it.optLong("created"))}?:0L)+1))
  if(browser!=null){j.put("browserPage",browser.page).put("browserAuth",!browser.cookie.isNullOrEmpty());browser.session()?.let{browserSessions[id]=it}}
  try{save(j);tasks[id]=j;return id}catch(e:Exception){browserSessions.remove(id);throw e}
 }
 @Synchronized fun importBlob(browser:BrowserSelection,file:File,name:String,checksum:String,queued:Boolean,folder:String,scheduledAt:Long):String{
  require(browser.blobId!=null&&file.isFile&&file.length()==browser.size&&browser.size in 0..BrowserPolicy.MAX_BLOB){"Browser temporary file expired"}
  require(scheduledAt>=0&&storage.folderValid(folder)){"Choose a writable download folder"}
  val hash=checksum.trim().lowercase();require(hash.isEmpty()||hash.matches(Regex("[0-9a-f]{32}|[0-9a-f]{64}"))){"Invalid checksum"}
  val id=UUID.randomUUID().toString();val target=dir(id).apply{mkdirs()}
  try{
   require(file.length()<=target.usableSpace){"Not enough free storage"}
   val sha=MessageDigest.getInstance("SHA-256");val md5=if(hash.length==32)MessageDigest.getInstance("MD5")else null
   var size=0L
   file.inputStream().use{input->part(id,0).outputStream().use{out->val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;size+=n;require(size<=browser.size);sha.update(b,0,n);md5?.update(b,0,n);out.write(b,0,n)};out.fd.sync()}}
   require(size==browser.size){"Browser file changed"}
   val actual=sha.digest().joinToString(""){"%02x".format(it)}
   require(hash.isEmpty()||hash==(md5?.digest()?.joinToString(""){"%02x".format(it)}?:actual)){"Checksum mismatch"}
   val now=System.currentTimeMillis()
   val j=JSONObject().put("id",id).put("url","").put("localBlob",true).put("name",DownloadPolicy.name(name.ifBlank{browser.name})).put("mime",browser.mime).put("size",size).put("sha256",actual).put("connections",1).put("wifi",false).put("resumable",false).put("state",if(scheduledAt>now)"scheduled" else "queued").put("created",now).put("folder",folder).put("scheduledAt",scheduledAt).put("manualQueue",queued&&scheduledAt==0L).put("priority","normal").put("order",maxOf(now,(tasks.values.maxOfOrNull{it.optLong("order",it.optLong("created"))}?:0L)+1))
   save(j);tasks[id]=j;return id
  }catch(e:Exception){target.deleteRecursively();throw e}
 }
 @Synchronized fun refreshBrowser(id:String,browser:BrowserSelection){
  val j=tasks[id]?:error("Download not found")
  require(!running.containsKey(id)&&!j.optBoolean("localBlob")&&browser.blobId==null&&j.optString("state") in listOf("paused","failed","waiting","queued","scheduled")&&j.optString("pending").isEmpty()){"Pause the download before refreshing its link"}
  val link=DownloadPolicy.url(browser.url)
  require(tasks.values.none{it!==j&&it.optString("url")==link&&it.optString("state") !in listOf("completed","cancelled","failed")}){"This link is already in the queue"}
  j.put("url",link).put("browserPage",browser.page).put("browserAuth",!browser.cookie.isNullOrEmpty()).put("manualQueue",false).put("scheduledAt",0)
  state(j,"paused");browser.session()?.let{browserSessions[id]=it}
 }
 @Synchronized fun settings():String=JSONObject().put("concurrent",prefs.getInt("concurrent",3)).put("limit",prefs.getLong("limit",0)).put("retries",prefs.getInt("retries",5)).put("autoResume",prefs.getBoolean("autoResume",true)).put("clipboard",prefs.getBoolean("clipboard",true)).put("notifications",prefs.getBoolean("notifications",true)).put("folder",prefs.getString("folder","")).put("keepAwake",prefs.getBoolean("keepAwake",false)).toString()
 @Synchronized fun configure(concurrent:Int,limit:Long,retries:Int,autoResume:Boolean,clipboard:Boolean,notifications:Boolean,folder:String,keepAwake:Boolean){
  require(concurrent in 1..3&&limit in 0..1000000000L&&retries in 0..10)
  require(storage.folderValid(folder)){"Choose a writable download folder"}
  prefs.edit().putInt("concurrent",concurrent).putLong("limit",limit).putInt("retries",retries).putBoolean("autoResume",autoResume).putBoolean("clipboard",clipboard).putBoolean("notifications",notifications).putString("folder",folder).putBoolean("keepAwake",keepAwake).apply()
  nextByteTime=0;localDeadline.clear();limitRevision++
 }
 @Synchronized fun action(id:String,action:String,value:String=""){
  val j=tasks[id]?:error("Download not found")
  val current=j.optString("state")
  when(action){
   "pause"->{if(current in listOf("queued","scheduled","waiting","connecting","downloading","verifying")){if(running.containsKey(id)){state(j,"pausing");running[id]?.set(true)}else state(j,"paused")}}
   "resume"->{if(!running.containsKey(id)&&current in listOf("paused","failed","waiting","queued","scheduled")){j.put("manualQueue",false).put("scheduledAt",0);state(j,"queued")}}
   "cancel"->{if(current!="completed"&&current!="publishing"){if(running.containsKey(id)){state(j,"cancelling");running[id]?.set(true)}else{require(j.optString("pending").isEmpty()){"Recover the interrupted export before cancelling"};clearParts(dir(id));browserSessions.remove(id);state(j,"cancelled")}}}
   "restart"->{require(!j.optBoolean("localBlob")&&!running.containsKey(id)&&current!="completed"&&j.optString("pending").isEmpty());clearParts(dir(id));j.remove("validator");j.remove("ranges");j.remove("sha256");j.put("manualQueue",false).put("scheduledAt",0).put("size",-1).put("retriesUsed",0).put("elapsed",0).put("sessionBytes",0).put("peak",0);j.remove("speedHistory");history.remove(id);state(j,"queued")}
   "url"->{require(!j.optBoolean("localBlob")&&!running.containsKey(id)&&current in listOf("paused","failed","waiting","queued","scheduled","cancelled")&&j.optString("pending").isEmpty());j.put("url",DownloadPolicy.url(value));j.remove("browserAuth");j.remove("browserPage");browserSessions.remove(id);save(j)}
   "rename"->{require(!running.containsKey(id)&&current!="completed"&&j.optString("pending").isEmpty());j.put("name",DownloadPolicy.name(value));save(j)}
   "delete"->{require(!running.containsKey(id)&&j.optString("pending").isEmpty());if(current=="completed"){val uri=j.optString("uri");if(uri.isNotEmpty())require(storage.delete(uri)){"File could not be deleted; use Remove history instead"}};require(dir(id).deleteRecursively());tasks.remove(id);browserSessions.remove(id);samples.remove(id);history.remove(id);segmentSamples.remove(id);lastCheckpoint.remove(id)}
   "forget"->{require(!running.containsKey(id)&&current in listOf("completed","cancelled")&&j.optString("pending").isEmpty());require(dir(id).deleteRecursively());tasks.remove(id);browserSessions.remove(id);history.remove(id);samples.remove(id)}
   "priority"->{require(value in listOf("low","normal","high"));j.put("priority",value);save(j)}
   "limit"->{val n=value.toLong();require(n in 0..1000000000L);j.put("limit",n);localDeadline.remove(id);limitRevision++;save(j)}
   "folder"->{require(!running.containsKey(id)&&current!="completed"&&j.optString("pending").isEmpty()&&storage.folderValid(value));j.put("folder",value);save(j)}
   "discardExport"->{require(!running.containsKey(id)&&current!="completed");j.remove("pending");j.remove("publishPhase");j.remove("publishName");save(j)}
   "schedule"->{require(!running.containsKey(id)&&current!="completed"&&j.optString("pending").isEmpty());val time=value.toLong();require(time>System.currentTimeMillis());j.put("scheduledAt",time).put("manualQueue",false);state(j,"scheduled")}
   "move"->{require(current in listOf("queued","scheduled","waiting"));val candidates=tasks.values.filter{it.optString("state") in listOf("queued","scheduled","waiting")}.sortedBy{it.optLong("order",it.optLong("created"))};val index=candidates.indexOf(j);val other=candidates.getOrNull(index+(if(value=="up")-1 else 1));if(other!=null){val a=j.optLong("order",j.optLong("created"));val b=other.optLong("order",other.optLong("created"));j.put("order",b);other.put("order",a);save(j);save(other)}}
   else->error("Unknown action")
  }
 }
 @Synchronized fun getUri(id:String):String=tasks[id]?.optString("uri").orEmpty()
 @Synchronized fun getUrl(id:String):String=tasks[id]?.optString("url").orEmpty()
 @Synchronized fun all(command:String){tasks.keys.toList().filter{val state=tasks[it]?.optString("state");state!="completed"&&(command!="resume"||state!="scheduled")}.forEach{action(it,command)}}
 @Synchronized fun promoteManual(){tasks.values.filter{it.optBoolean("manualQueue")&&it.optString("state")=="queued"}.forEach{it.put("manualQueue",false);save(it)}}
 @Synchronized fun nextWake():Long=tasks.values.filter{it.optString("state")=="scheduled"}.minOfOrNull{it.optLong("scheduledAt")}?:0L
 @Synchronized fun markDue(){tasks.values.filter{it.optString("state")=="scheduled"&&it.optLong("scheduledAt")<=System.currentTimeMillis()}.forEach{it.put("manualQueue",false);state(it,"queued")}}
 @Synchronized fun hasReady():Boolean=tasks.values.any{it.optString("state") in listOf("queued","waiting")&&!it.optBoolean("manualQueue")}
 @Synchronized fun shouldRestore():Boolean=prefs.getBoolean("autoResume",true)&&hasReady()
 @Synchronized fun taskCountReady():Int=tasks.values.count{it.optString("state") in listOf("queued","waiting")&&!it.optBoolean("manualQueue")}
 @Synchronized fun notificationsEnabled()=prefs.getBoolean("notifications",true)
 @Synchronized fun stopActive(){running.keys.toList().forEach{id->val j=tasks[id];if(j!=null&&j.optString("state") !in listOf("completed","cancelled","cancelling")){state(j,"pausing");running[id]?.set(true)}}}
 @Synchronized private fun networkAllowed(id:String)=connected(tasks[id]?.optBoolean("wifi")==true)
 private fun connected(wifi:Boolean):Boolean{
  val cm=context.getSystemService(ConnectivityManager::class.java)
  val caps=cm.getNetworkCapabilities(cm.activeNetwork)?:return false
  return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&(!wifi||caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
 }
 @Synchronized fun tick():Boolean{
  markDue()
  for(j in tasks.values.sortedWith(compareByDescending<JSONObject>{when(it.optString("priority")){"high","true"->2;"low"->0;else->1}}.thenBy{it.optLong("order",it.optLong("created"))})){
   if(running.size>=prefs.getInt("concurrent",3))break
   val id=j.getString("id")
   if(j.optString("state") !in listOf("queued","waiting")||running.containsKey(id))continue
   if(j.optBoolean("manualQueue")&&running.isEmpty())continue
   if(j.optBoolean("manualQueue")){j.put("manualQueue",false);save(j)}
   if(j.optString("pending").isEmpty()&&j.optString("sha256").isEmpty()&&!connected(j.optBoolean("wifi"))){if(j.optString("state")!="waiting")state(j,"waiting","Waiting for connection");continue}
   val stop=AtomicBoolean(false);running[id]=stop;state(j,"connecting");jobs.execute{run(j,stop)}
  }
  return running.isNotEmpty()||hasReady()
 }
 @Synchronized fun snapshot():String{
  val now=android.os.SystemClock.elapsedRealtime()
  val arr=JSONArray()
  for((id,j) in tasks.entries.sortedBy{it.value.optLong("order",it.value.optLong("created"))}){
   val copy=JSONObject(j.toString());copy.remove("url");copy.remove("validator");copy.remove("source");copy.put("exportRecovery",j.optString("pending").isNotEmpty());copy.remove("pending");copy.remove("checksum");copy.remove("publishName");copy.remove("publishPhase");copy.remove("sha256");copy.remove("uri");copy.remove("speedHistory")
   val ranges=j.optJSONArray("ranges")
   val rows=JSONArray();var done=0L
   if(j.optString("state")=="completed"){done=j.optLong("size",0);if(ranges!=null)for(i in 0 until ranges.length()){val r=ranges.getJSONArray(i);val size=r.getLong(1)-r.getLong(0)+1;rows.put(JSONObject().put("done",size).put("size",size).put("speed",0))}}
   else if(ranges!=null){val per=segmentSamples.getOrPut(id){mutableMapOf()};for(i in 0 until ranges.length()){val r=ranges.getJSONArray(i);val size=r.getLong(1)-r.getLong(0)+1;val n=part(id,i).length().coerceAtMost(size.coerceAtLeast(0));done+=n;val old=per[i];val moving=j.optString("state")=="downloading";val speed=if(!moving||old==null)0L else if(now-old.at<750)old.speed else ((n-old.done).coerceAtLeast(0)*1000.0/(now-old.at)).toLong();if(old==null||!moving||now-old.at>=750)per[i]=Sample(n,now,speed);rows.put(JSONObject().put("done",n).put("size",size).put("speed",speed))}}
   else done=part(id,0).length()
   val prev=samples[id];val moving=j.optString("state")=="downloading"
   val speed=if(!moving||prev==null)0L else if(now-prev.at<750)prev.speed else ((done-prev.done).coerceAtLeast(0)*1000.0/(now-prev.at)).toLong()
   if(prev==null||!moving||now-prev.at>=750){samples[id]=Sample(done,now,speed);if(moving){val h=history.getOrPut(id){ArrayDeque()};h.addLast(speed);while(h.size>60)h.removeFirst();j.put("peak",maxOf(j.optLong("peak"),speed))}}
   var begin=started[id]
   if(begin!=null&&now-(lastCheckpoint[id]?:begin.second)>=5000){j.put("sessionBytes",j.optLong("sessionBytes")+(done-begin.first).coerceAtLeast(0));j.put("elapsed",j.optLong("elapsed")+(now-begin.second).coerceAtLeast(0));started[id]=done to now;lastCheckpoint[id]=now;begin=started[id];j.put("speedHistory",JSONArray(history[id]?.toList()?:emptyList<Long>()));runCatching{save(j)}}
   val elapsed=j.optLong("elapsed")+if(begin!=null)(now-begin.second).coerceAtLeast(0) else 0L
   val avg=if(elapsed>0) ((j.optLong("sessionBytes")+if(begin!=null)(done-begin.first).coerceAtLeast(0) else 0L)*1000.0/elapsed).toLong() else 0L
   copy.put("done",done).put("speed",speed).put("segments",rows).put("history",JSONArray(history[id]?.toList()?:emptyList<Long>())).put("elapsed",elapsed).put("average",avg).put("peak",j.optLong("peak"));arr.put(copy)
  }
  return arr.toString()
 }
 private class HttpFailure(val code:Int,val retryAfter:Long?=null):IOException("HTTP $code")
 private class RangeRejected:IOException("Server rejected byte-range requests")
 private class Changed:IOException("Remote file changed; restart to download the new version")
 private class ResumeUnavailable:IOException("Server no longer supports resume; restart to download again")
 private class Stopped:IOException("Stopped")
 private class NetworkUnavailable:IOException("Network unavailable")
 private fun check(stop:AtomicBoolean){if(stop.get()||Thread.currentThread().isInterrupted)throw Stopped()}
 private fun request(link:String,range:String?,validator:String?=null,session:BrowserRequestSession?=null):HttpURLConnection{
  var current=URL(link)
  repeat(8){
   val c=current.openConnection() as HttpURLConnection
   c.instanceFollowRedirects=false;c.connectTimeout=15000;c.readTimeout=15000
   c.setRequestProperty("Accept-Encoding","identity")
   session?.headersFor(current.toString())?.forEach{(key,value)->c.setRequestProperty(key,value)}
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
 private fun probe(link:String,tryRange:Boolean=true,session:BrowserRequestSession?=null):Meta{
  val c=request(link,if(tryRange)"bytes=0-0" else null,session=session)
  try{
   val code=c.responseCode
   val r=DownloadPolicy.range(c.getHeaderField("Content-Range"))
   if(tryRange&&((code==416&&c.getHeaderField("Content-Range")!="bytes */0")||(code==206&&(r==null||r.first!=0L||r.last!=0L)))){c.disconnect();return probe(link,false,session)}
   if(code!=200&&!(tryRange&&code==206)&&!(tryRange&&code==416&&c.getHeaderField("Content-Range")=="bytes */0"))throw HttpFailure(code,DownloadPolicy.retryAfter(c.getHeaderField("Retry-After")))
   val size=if(code==206)r!!.total else if(code==416)0L else c.contentLengthLong
   val validator=DownloadPolicy.validator(c.getHeaderField("ETag"),c.getHeaderField("Last-Modified"))
   val filename=runCatching{android.webkit.URLUtil.guessFileName(c.url.toString(),c.getHeaderField("Content-Disposition"),c.contentType)}.getOrDefault("download")
   val mime=c.contentType?.substringBefore(';')?.trim().orEmpty()
   if(mime.equals("text/html",true)&&!c.getHeaderField("Content-Disposition").orEmpty().contains("attachment",true)&&!c.url.path.endsWith(".html",true)&&!c.url.path.endsWith(".htm",true))throw IllegalArgumentException("The link returned a webpage, not a direct download")
   require(c.getHeaderField("Content-Encoding").orEmpty().let{it.isEmpty()||it.equals("identity",true)}){"Unexpected compressed response"}
   return Meta(size,code==206&&validator.isNotEmpty(),validator,DownloadPolicy.name(filename),mime,c.url.toString())
  }finally{c.disconnect()}
 }
 private fun clearParts(dir:File){dir.listFiles()?.filter{it.name.startsWith("part-")}?.forEach{require(it.delete()){"Could not remove partial file"}}}
 private fun retry(stop:AtomicBoolean,id:String,aborted:()->Boolean={false},action:()->Unit){
  var attempt=0
  while(true){check(stop);if(aborted())throw Stopped();try{action();return}catch(e:Exception){
   if(e is Stopped||e is NetworkUnavailable||e is Changed||e is RangeRejected||e is SecurityException||e is javax.net.ssl.SSLException||e is IllegalArgumentException||e is HttpFailure&&(!DownloadPolicy.transient(e.code)||(e.retryAfter?:0)>120)||attempt>=prefs.getInt("retries",5))throw e
   attempt++;synchronized(this){tasks[id]?.let{it.put("retriesUsed",it.optLong("retriesUsed")+1)}}
   val end=android.os.SystemClock.elapsedRealtime()+DownloadPolicy.retryDelay(attempt,(e as? HttpFailure)?.retryAfter)
   while(android.os.SystemClock.elapsedRealtime()<end){check(stop);if(aborted())throw Stopped();if(!networkAllowed(id))throw NetworkUnavailable();Thread.sleep(200)}
  }}
 }
 private var nextByteTime=0L
 @Volatile private var limitRevision=0L
 @Synchronized private fun readSize(id:String,max:Int):Int{val limits=listOf(prefs.getLong("limit",0),tasks[id]?.optLong("limit")?:0L).filter{it>0};return if(limits.isEmpty())max else minOf(max.toLong(),(limits.minOrNull()!!/128).coerceAtLeast(1)).toInt()}
 private fun throttle(id:String,n:Int,stop:AtomicBoolean,aborted:()->Boolean){
  val revision=limitRevision
  val deadline=synchronized(this){val now=System.nanoTime();val global=prefs.getLong("limit",0);val local=tasks[id]?.optLong("limit")?:0L
   if(global>0)nextByteTime=maxOf(now,nextByteTime)+n*1000000000L/global
   val own=if(local>0)(maxOf(now,localDeadline[id]?:0L)+n*1000000000L/local).also{localDeadline[id]=it} else now
   maxOf(if(global>0)nextByteTime else now,own)
  }
  while(System.nanoTime()<deadline&&revision==limitRevision){check(stop);if(aborted())throw Stopped();if(!networkAllowed(id))throw NetworkUnavailable();Thread.sleep(minOf(100L,maxOf(1L,(deadline-System.nanoTime())/1000000)))}
 }
 private fun transfer(id:String,index:Int,range:DownloadPolicy.Part?,meta:Meta,link:String,stop:AtomicBoolean,aborted:()->Boolean={false}){
  val file=part(id,index)
  retry(stop,id,aborted){
   if(!networkAllowed(id))throw NetworkUnavailable()
   val existing=if(range!=null)file.length() else 0L
   if(range!=null&&existing==range.length)return@retry
   if(range!=null&&existing>range.length)throw Changed()
   val start=range?.let{it.start+existing}
   val c=request(link,range?.let{"bytes=$start-${it.end}"},meta.validator,browserSessions[id])
   try{
    val code=c.responseCode
    if(range!=null&&code==200)throw RangeRejected()
    if(range!=null&&code==416)throw Changed()
    if(code!=(if(range==null)200 else 206))throw HttpFailure(code,DownloadPolicy.retryAfter(c.getHeaderField("Retry-After")))
    if(!DownloadPolicy.sameResource(c.url.toString(),meta.source))throw Changed()
    val mark=DownloadPolicy.validator(c.getHeaderField("ETag"),c.getHeaderField("Last-Modified"))
    if(meta.validator.isNotEmpty()&&mark!=meta.validator)throw Changed()
    if(!c.getHeaderField("Content-Encoding").orEmpty().let{it.isEmpty()||it.equals("identity",true)})throw Changed()
    if(range!=null&&DownloadPolicy.range(c.getHeaderField("Content-Range"))!=DownloadPolicy.Range(start!!,range.end,meta.size))throw RangeRejected()
    if(range==null&&meta.size>=0L&&c.contentLengthLong>=0&&c.contentLengthLong!=meta.size)throw Changed()
    val expected=range?.let{it.length-existing}?:meta.size
    var got=0L
    c.inputStream.use{input->java.io.FileOutputStream(file,range!=null).use{out->
     val buffer=ByteArray(64*1024)
     try{while(true){check(stop);if(aborted())throw Stopped();if(!networkAllowed(id))throw NetworkUnavailable();val n=input.read(buffer,0,readSize(id,buffer.size));if(n<0)break
      if(expected>=0&&n>expected-got)throw Changed()
      throttle(id,n,stop,aborted);out.write(buffer,0,n);got+=n
     }}finally{out.fd.sync()}
    }}
    if(expected>=0&&got!=expected)throw IOException("Incomplete response")
   }finally{c.disconnect()}
  }
 }
 private fun run(j:JSONObject,stop:AtomicBoolean){
  val id=j.getString("id");val folder=dir(id)
  try{
   check(stop)
   if(j.optString("pending").isNotEmpty()){
    val recovered=storage.recover(j)
    synchronized(this){j.remove("pending");j.remove("publishPhase");j.remove("publishName");if(recovered!=null){j.put("uri",recovered.first).put("name",recovered.second);state(j,"completed")}else save(j)}
    if(recovered!=null){clearParts(folder);return}
   }
   val verified=j.optString("sha256")
   if(verified.isNotEmpty()){
    val old=j.optJSONArray("ranges");val ranges=if(old==null)emptyList() else List(old.length()){i->old.getJSONArray(i).let{DownloadPolicy.Part(it.getLong(0),it.getLong(1))}}
    val files=if(ranges.isEmpty())listOf(part(id,0))else ranges.indices.map{part(id,it)}
    require(files.all{it.isFile}&&files.sumOf{it.length()}==j.optLong("size")&&(ranges.isEmpty()||DownloadPolicy.validParts(j.optLong("size"),ranges)&&ranges.indices.all{files[it].length()==ranges[it].length})){"Verified temporary data is missing; restart required"}
    val md=MessageDigest.getInstance("SHA-256");files.forEach{file->file.inputStream().use{input->val b=ByteArray(65536);while(true){check(stop);val n=input.read(b);if(n<0)break;md.update(b,0,n)}}}
    require(md.digest().joinToString(""){"%02x".format(it)}==verified){"Stored temporary file checksum mismatch; restart required"}
    synchronized(this){check(stop);state(j,"publishing")}
    completeExport(j,files,stop);clearParts(folder);return
   }
   val link=j.getString("url")
   var found:Meta?=null
   retry(stop,id){found=probe(link,session=browserSessions[id])}
   var meta=found!!
   val previous=j.optString("validator")
   val priorBytes=folder.listFiles()?.any{it.name.startsWith("part-")&&it.length()>0}==true
   if(priorBytes&&j.optJSONArray("ranges")!=null&&(previous!=meta.validator||previous.isEmpty()||j.optLong("size")!=meta.size||j.optString("source")!=meta.source&&!(previous.startsWith("\"")&&(DownloadPolicy.sameResource(j.optString("source"),meta.source)||j.optString("checksum").isNotEmpty()))))throw Changed()
   if(priorBytes&&j.optJSONArray("ranges")!=null&&!meta.range)throw ResumeUnavailable()
   if(!meta.range||!priorBytes)clearParts(folder)
   var ranges=if(meta.range&&meta.size>0){
    val old=j.optJSONArray("ranges")
    if(priorBytes&&old!=null)List(old.length()){i->old.getJSONArray(i).let{DownloadPolicy.Part(it.getLong(0),it.getLong(1))}}
    else DownloadPolicy.workParts(meta.size,j.optInt("connections").takeIf{it>0}?:8)
   }else emptyList()
   require(ranges.isEmpty()||DownloadPolicy.validParts(meta.size,ranges)){"Invalid saved segment layout; restart required"}
   require(ranges.indices.all{part(id,it).length()<=ranges[it].length}){"Invalid saved segment size; restart required"}
   synchronized(this){
    check(stop)
    started[id]=(if(ranges.isEmpty())0L else ranges.indices.sumOf{part(id,it).length()}) to android.os.SystemClock.elapsedRealtime()
    j.put("size",meta.size).put("validator",meta.validator).put("source",meta.source).put("mime",meta.mime)
    if(j.optString("name").isEmpty())j.put("name",meta.name)
    j.put("resumable",meta.range).put("activeConnections",if(ranges.isEmpty())1 else 0)
    if(ranges.isNotEmpty())j.put("ranges",JSONArray().apply{ranges.forEach{put(JSONArray().put(it.start).put(it.end))}})else j.remove("ranges")
    state(j,"downloading")
   }
   val need=if(meta.size<0)0 else meta.size-(folder.listFiles()?.filter{it.name.startsWith("part-")}?.sumOf{it.length()}?:0L)
   require(need<=folder.usableSpace){"Not enough free storage"}
   if(ranges.isNotEmpty()){
    fun downloadParts(workers:Int):Throwable?{
     val queue=AtomicInteger(0);val failure=AtomicReference<Throwable?>(null)
     synchronized(this){j.put("activeConnections",workers);save(j)}
     val indices=ranges.indices.sortedByDescending{ranges[it].length-part(id,it).length()}
     val currentMeta=meta;val currentRanges=ranges
     val futures=List(minOf(workers,indices.size)){partsPool.submit{
      try{while(failure.get()==null&&!stop.get()){
       val next=queue.getAndIncrement();if(next>=indices.size)break
       val i=indices[next];transfer(id,i,currentRanges[i],currentMeta,link,stop){failure.get()!=null}
      }}catch(e:Throwable){failure.compareAndSet(null,e)}
     }}
     for(f in futures)try{f.get()}catch(e:Exception){failure.compareAndSet(null,e.cause?:e)}
     check(stop);return failure.get()
    }
    val workers=DownloadPolicy.workerCount(j.optInt("connections"),running.size)
    var failure=downloadParts(workers)
    if(failure is HttpFailure&&(failure.code==429||failure.code==503)&&(failure.retryAfter?:0)<=120&&workers>1&&!stop.get()){
     val until=android.os.SystemClock.elapsedRealtime()+DownloadPolicy.retryDelay(3,failure.retryAfter)
     while(android.os.SystemClock.elapsedRealtime()<until){check(stop);Thread.sleep(200)}
     failure=downloadParts(1)
    }
    if(failure!=null){
     if(failure is RangeRejected&&!stop.get()&&ranges.indices.none{part(id,it).length()>0}){
      clearParts(folder);ranges=emptyList();meta=meta.copy(range=false)
      synchronized(this){j.remove("ranges");j.put("resumable",false).put("activeConnections",1);save(j)}
      transfer(id,0,null,meta,link,stop)
     }else throw failure
    }
   }else if(meta.size==0L)part(id,0).createNewFile() else transfer(id,0,null,meta,link,stop)
   check(stop)
   val files=if(ranges.isEmpty())listOf(part(id,0))else ranges.indices.map{part(id,it)}
   if(ranges.isNotEmpty())require(ranges.indices.all{files[it].length()==ranges[it].length}){"Segment size verification failed"}
   val size=files.sumOf{it.length()}
   if(meta.size>=0&&size!=meta.size)throw IOException("File size verification failed")
   synchronized(this){check(stop);j.put("size",size);state(j,"verifying")}
   val hash=j.optString("checksum")
   val sha=MessageDigest.getInstance("SHA-256")
   val md5=if(hash.length==32)MessageDigest.getInstance("MD5") else null
   files.forEach{file->file.inputStream().use{input->val b=ByteArray(65536);while(true){check(stop);val n=input.read(b);if(n<0)break;sha.update(b,0,n);md5?.update(b,0,n)}}}
   val actual=sha.digest().joinToString(""){"%02x".format(it)}
   val requested=md5?.digest()?.joinToString(""){"%02x".format(it)}?:actual
   require(hash.isEmpty()||requested==hash){"Checksum mismatch; restart required"}
   synchronized(this){check(stop);j.put("sha256",actual);state(j,"publishing")}
   completeExport(j,files,stop)
   clearParts(folder)
  }catch(e:Throwable){
   synchronized(this){
    val current=j.optString("state")
    if(current=="completed"){}else if(current=="cancelling"){if(runCatching{clearParts(folder)}.isSuccess)state(j,"cancelled") else state(j,"failed","Could not remove partial data; retry cancel")}
    else if(stop.get())state(j,"paused")
    else if(e is NetworkUnavailable||j.optString("sha256").isEmpty()&&!connected(j.optBoolean("wifi")))state(j,"waiting","Waiting for connection")
    else state(j,"failed",when(e){is HttpFailure->if(e.code in listOf(401,403,410)&&j.optString("browserPage").isNotEmpty())"Link or browser session expired; refresh link in Mini Browser" else e.message.orEmpty();is Changed,is RangeRejected,is ResumeUnavailable,is IllegalArgumentException->e.message.orEmpty();is SecurityException->"Storage access denied; choose the folder again";is javax.net.ssl.SSLException->"TLS verification failed";else->"Download interrupted; retry or check storage"})
   }
  }finally{synchronized(this){val begin=started.remove(id);if(begin!=null){val done=if(j.optString("state")=="completed")j.optLong("size") else folder.listFiles()?.filter{it.name.startsWith("part-")}?.sumOf{it.length()}?:0L;j.put("sessionBytes",j.optLong("sessionBytes")+(done-begin.first).coerceAtLeast(0));j.put("elapsed",j.optLong("elapsed")+(android.os.SystemClock.elapsedRealtime()-begin.second).coerceAtLeast(0))};j.put("activeConnections",0).put("speedHistory",JSONArray(history[id]?.toList()?:emptyList<Long>()));running.remove(id);if(j.optString("state") in listOf("completed","cancelled"))browserSessions.remove(id);localDeadline.remove(id);lastCheckpoint.remove(id);segmentSamples.remove(id);runCatching{save(j)}}}
 }
 private fun completeExport(j:JSONObject,files:List<File>,stop:AtomicBoolean){
  val result=storage.publish(j,files,{check(stop)}){uri,phase,name->synchronized(this){j.put("pending",uri).put("publishPhase",phase).put("publishName",name);save(j)}}
  synchronized(this){j.put("uri",result.first).put("name",result.second);j.remove("pending");j.remove("publishPhase");j.remove("publishName");state(j,"completed")}
 }
}
