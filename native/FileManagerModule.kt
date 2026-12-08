package com.qtools.originos

import android.content.ClipData
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.facebook.react.bridge.*
import com.facebook.react.common.LifecycleState
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal object DaemonFileTransfer{
 // Editors receive a bounded, read-only import, never a general daemon client.
 fun copy(context:android.content.Context,path:String,out:OutputStream,limit:Long,cancel:()->Unit={}):Long=
  copy(DaemonClient(context),path,out,limit,cancel)
 fun copy(client:DaemonClient,path:String,out:OutputStream,limit:Long,cancel:()->Unit={}):Long{
  val stat=JSONObject(client.call("file.stat",JSONObject().put("path",path)))
  require(stat.getString("kind")=="file"&&stat.getBoolean("readable")){"File unavailable"}
  val size=stat.getLong("bytes");require(size in 0..limit){"File exceeds transfer limit"}
  var offset=0L;var fingerprint=""
  do{
   cancel()
   val r=JSONObject(client.call("file.chunk",JSONObject().put("path",path).put("offset",offset).put("fingerprint",fingerprint)))
   require(r.getLong("size")==size)
   val mark=r.getString("fingerprint");require(mark.isNotEmpty()&&(fingerprint.isEmpty()||fingerprint==mark)){"File changed"};fingerprint=mark
   val data=android.util.Base64.decode(r.getString("data"),android.util.Base64.NO_WRAP)
   require(data.size<=1024*1024&&offset+data.size<=size&&(data.isNotEmpty()||offset==size)){"Invalid file chunk"}
   out.write(data);offset+=data.size
  }while(offset<size)
  cancel();return offset
 }
}
class FileManagerModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
 override fun getName()="QToolsFileManager"
 private val worker=Executors.newSingleThreadExecutor()
 private val busy=AtomicBoolean(false)
 private val main=Handler(Looper.getMainLooper())
 @Volatile private var closed=false
 private val allowed=setOf("file.list","file.stat","file.create","file.rename","file.text","file.save","file.enqueue","file.jobs","file.control","file.result","file.clear","file.hatch.status","file.hatch.recoveries")
 private fun foreground(){check(!closed&&react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open File Manager first"}}
 private fun submit(p:Promise,work:()->Any?){
  if(closed||!busy.compareAndSet(false,true)){p.reject("FILE_BUSY","File Manager is busy or closed");return}
  try{worker.execute{
   var result:Any?=null;var failure:Exception?=null
   try{foreground();result=work()}catch(e:Exception){failure=e}finally{busy.set(false)}
   if(failure==null)p.resolve(result)else p.reject("FILE_MANAGER",failure)
  }}catch(e:Exception){busy.set(false);p.reject("FILE_MANAGER",e)}
 }
 private fun client():DaemonClient{
  val c=DaemonClient(react);val status=c.status(2500);val caps=status.getJSONArray("capabilities")
  check((0 until caps.length()).any{caps.getString(it)=="File Manager"}){"Reactivate the updated QTools daemon for File Manager"}
  return c
 }
 @ReactMethod fun status(p:Promise)=submit(p){client();true}
 @ReactMethod fun request(op:String,raw:String,p:Promise)=submit(p){
  require(op in allowed&&raw.toByteArray(Charsets.UTF_8).size<=60000){"Unsupported or oversized file request"}
  client().call(op,JSONObject(raw))
 }
 private val prefs get()=react.getSharedPreferences("qtools_file_manager",android.content.Context.MODE_PRIVATE)
 @ReactMethod fun preferences(p:Promise){p.resolve(prefs.getString("state","{}"))}
 @ReactMethod fun savePreferences(raw:String,p:Promise){
  try{require(raw.length<=32768);JSONObject(raw);check(prefs.edit().putString("state",raw).commit());p.resolve(true)}catch(e:Exception){p.reject("FILE_PREFS",e)}
 }
 @ReactMethod fun open(path:String,mode:String,p:Promise)=submit(p){
  require(mode in setOf("open","share","install"))
  val name=FileManagerPolicy.name(FileManagerPolicy.normalize(path).fileName.toString())
  if(mode=="install")require(name.endsWith(".apk",true)){"Select an APK"}
  val dir=File(react.cacheDir,"file_manager_exports").apply{mkdirs()}
  dir.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>24*60*60*1000L}?.forEach{it.deleteRecursively()}
  require((dir.listFiles()?.size?:0)<8){"Too many recent exports"}
  val job=File(dir,UUID.randomUUID().toString());check(job.mkdir())
  val file=File(job,name);var sent=false
  try{
   val limit=ApkArchivePolicy.storageLimit(dir,ApkArchivePolicy.MAX_APK)
   file.outputStream().use{out->DaemonFileTransfer.copy(client(),path,out,limit){check(!closed){"File Manager closed"}}}
   val uri=FileProvider.getUriForFile(react,react.packageName+".exports",file)
   if(mode=="install"){foreground();val result=ToolInstaller.install(react,listOf(uri));sent=true;result}
   else{
    val mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.',"").lowercase())?:"application/octet-stream"
    val intent=if(mode=="share")Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri)else Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
    intent.clipData=ClipData.newRawUri(name,uri);intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val launch=FutureTask<Boolean>{foreground();currentActivity!!.startActivity(Intent.createChooser(intent,if(mode=="share")"Share file" else "Open with"));true}
    check(main.post(launch));try{launch.get(5,TimeUnit.SECONDS)}finally{launch.cancel(false)}
    sent=true;"Opened"
   }
  }finally{if(!sent||mode=="install")job.deleteRecursively()}
 }
 @ReactMethod fun preview(path:String,p:Promise)=submit(p){
  val data=java.io.ByteArrayOutputStream()
  DaemonFileTransfer.copy(client(),path,data,8*ApkArchivePolicy.MIB)
  val bytes=data.toByteArray();val options=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
  android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
  require(options.outWidth in 1..16384&&options.outHeight in 1..16384){"Unsupported image"}
  var sample=1;while(options.outWidth/sample>1024||options.outHeight/sample>1024)sample*=2
  val bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,android.graphics.BitmapFactory.Options().apply{inSampleSize=sample})?:error("Image decode failed")
  try{val out=java.io.ByteArrayOutputStream();check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,80,out));require(out.size()<=2*ApkArchivePolicy.MIB); "data:image/jpeg;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP)}finally{bitmap.recycle()}
 }
 @ReactMethod fun clearCache(p:Promise)=submit(p){
  // Recent shares can still be in use by external viewers; only expire old exports.
  val dir=File(react.cacheDir,"file_manager_exports")
  dir.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>24*60*60*1000L}?.forEach{it.deleteRecursively()}
  true
 }
 @ReactMethod fun installStatus(p:Promise){try{p.resolve(ToolInstaller.status(react))}catch(e:Exception){p.reject("FILE_INSTALL",e)}}
 @ReactMethod fun confirmInstall(id:String,p:Promise)=submit(p){
  val intent=ToolInstaller.confirmation(react,id)
  val launch=FutureTask<Boolean>{foreground();currentActivity!!.startActivity(intent);true}
  check(main.post(launch));try{launch.get(5,TimeUnit.SECONDS)}finally{launch.cancel(false)}
 }
 @ReactMethod fun cancelInstall(id:String,p:Promise)=submit(p){ToolInstaller.cancel(react,id)}
 override fun invalidate(){closed=true;worker.shutdown();super.invalidate()}
}
