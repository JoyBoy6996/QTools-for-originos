package com.qtools.originos

import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Unprivileged APK editor. All parsing and file writes are on a dedicated serial worker. */
class ApkEditorModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
 override fun getName()="QToolsApkEditor"
 private val workspace=ApkWorkspace(react)
 private val worker=Executors.newSingleThreadExecutor()
 private val main=Handler(Looper.getMainLooper())
 private val busy=AtomicBoolean(false)
 private val cancelled=AtomicBoolean(false)
 @Volatile private var closed=false
 @Volatile private var stage=""
 @Volatile private var keyUri:Uri?=null
 private companion object{val pickerCode=java.util.concurrent.atomic.AtomicInteger(0x5200)}
 private data class Picker(val code:Int,val promise:Promise,val work:(Uri)->Any?)
 @Volatile private var picker:Picker?=null
 private fun cancelCheck(){check(!closed&&!cancelled.get()&&!Thread.currentThread().isInterrupted){"Operation cancelled"}}
 private fun submit(p:Promise,work:()->Any?){
  if(closed){p.reject("CLOSED","APK Editor closed");return}
  if(picker!=null||!busy.compareAndSet(false,true)){p.reject("BUSY","APK Editor is busy");return}
  if(!ApkEditorGate.enter()){busy.set(false);p.reject("BUSY","Another APK editor operation is still running");return}
  cancelled.set(false)
  try{worker.execute{
   var result:Any?=null;var failure:Throwable?=null
   try{cancelCheck();result=work()}
   catch(e:OutOfMemoryError){failure=IllegalStateException("APK exceeds available memory; try a smaller APK")}
   catch(e:StackOverflowError){failure=IllegalStateException("Unsupported resource nesting")}
   catch(e:Exception){failure=e}
   finally{stage="";ApkEditorGate.leave();busy.set(false)}
   val error=failure;if(error!=null)p.reject("APK_EDITOR",error.message?:error.javaClass.simpleName,error)else p.resolve(result)
  }}catch(e:Exception){ApkEditorGate.leave();busy.set(false);p.reject("APK_EDITOR",e)}
 }
 private fun pick(p:Promise,mime:String="*/*",name:String?=null,work:(Uri)->Any?){
  main.post{
   if(closed||picker!=null||busy.get()){p.reject("BUSY","APK Editor is busy");return@post}
   try{
    val a=currentActivity?:error("Open QTools first")
    val intent=if(name==null)Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime)else Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).putExtra(Intent.EXTRA_TITLE,name)
    val code=pickerCode.getAndUpdate{if(it>=0x5fff)0x5200 else it+1}
    intent.addCategory(Intent.CATEGORY_OPENABLE);picker=Picker(code,p,work);a.startActivityForResult(intent,code)
   }catch(e:Exception){picker=null;p.reject("APK_PICKER",e)}
  }
 }
 private val events=object:BaseActivityEventListener(){
  override fun onActivityResult(activity:Activity,requestCode:Int,resultCode:Int,data:Intent?){
   val pending=picker?:return;if(requestCode!=pending.code)return;picker=null
   val uri=data?.data
   if(resultCode!=Activity.RESULT_OK||uri==null){pending.promise.resolve(null);return}
   if(uri.scheme!="content"){pending.promise.reject("APK_PICKER","Select a file through Android storage");return}
   submit(pending.promise){pending.work(uri)}
  }
 }
 override fun initialize(){super.initialize();react.addActivityEventListener(events)}
 private fun stream(uri:Uri)=checkNotNull(react.contentResolver.openInputStream(uri)){"Selected document unavailable"}
 private fun fingerprint(s:JSONObject)=java.security.MessageDigest.getInstance("SHA-256").digest(s.toString().toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
 private fun hashFile(f:File):String{
  val digest=java.security.MessageDigest.getInstance("SHA-256");val buf=ByteArray(65536);var count=0L
  f.inputStream().use{input->while(true){cancelCheck();val n=input.read(buf);if(n<0)break;if(n==0)continue;count+=n;require(count<=ApkArchivePolicy.MAX_APK);digest.update(buf,0,n)}}
  require(count==f.length());return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
 }
 private fun verified(d:File,s:JSONObject,strict:Boolean=false):File?{
  val f=File(d,"signed.apk");val marker=File(d,"signed.state")
  val data=try{if(!f.isFile||!marker.isFile||marker.length() !in 1L..1024L)return null;JSONObject(marker.readText())}catch(_:Exception){return null}
  if(data.optString("revision")!=fingerprint(s)||data.optLong("size")!=f.length()||f.length() !in 1L..ApkArchivePolicy.MAX_APK)return null
  if(strict)check(hashFile(f)==data.getString("sha256")){"Verified output changed; rebuild APK"}
  return f
 }
 private fun describe(d:File,s:JSONObject,info:JSONObject):String{
  val valid=verified(d,s)!=null
  val certificate=if(valid)runCatching{JSONObject(File(d,"signed.state").readText()).getString("certificate")}.getOrNull()else null
  return info.put("id",d.name).put("originalLabel",s.getString("label")).put("bytes",workspace.original(d).length())
   .put("cursor",s.getInt("cursor")).put("history",s.getJSONArray("edits").length()).put("changes",JSONArray(workspace.active(s).map{it.getString("kind")+(if(it.has("path"))": "+it.getString("path")else "")}))
   .put("built",valid).put("certificate",certificate?:JSONObject.NULL).toString()
 }
 private fun <T> edited(d:File,s:JSONObject,work:(com.reandroid.apk.ApkModule)->T):T=ApkEditorEngine.open(workspace.original(d)){a->
  for(e in workspace.active(s)){cancelCheck();ApkEditorEngine.apply(a,e){workspace.blob(d,it)}}
  cancelCheck();work(a)
 }
 private fun current(d:File):String{val s=workspace.state(d);return edited(d,s){describe(d,s,ApkEditorEngine.info(it))}}
 private fun importFile(copy:(File)->Unit):String{
  val d=workspace.create();var complete=false
  try{
   stage="Copying APK";val f=workspace.original(d);copy(f);cancelCheck()
   stage="Validating archive";ApkArchivePolicy.validate(f,cancel=::cancelCheck)
   val info=ApkEditorEngine.open(f){ApkEditorEngine.info(it)}
   @Suppress("DEPRECATION")
   val archive=react.packageManager.getPackageArchiveInfo(f.absolutePath,0)?:error("Android could not parse this APK")
   require(archive.packageName==info.getString("packageName"))
   val label=try{val app=archive.applicationInfo;if(app!=null){app.sourceDir=f.absolutePath;app.publicSourceDir=f.absolutePath;app.loadLabel(react.packageManager).toString()}else archive.packageName}catch(_:Exception){archive.packageName}
   val s=JSONObject().put("label",label.take(200)).put("packageName",archive.packageName).put("edits",JSONArray()).put("cursor",0)
   val result=describe(d,s,info);cancelCheck();workspace.save(d,s);complete=true;return result
  }finally{if(!complete)d.deleteRecursively()}
 }
 @ReactMethod fun projects(p:Promise)=submit(p){workspace.cleanup();workspace.list().toString()}
 @ReactMethod fun status(p:Promise){p.resolve(JSONObject().put("busy",busy.get()).put("stage",stage).toString())}
 @ReactMethod fun cancel(){cancelled.set(true);main.post{picker?.promise?.resolve(null);picker=null}}
 @ReactMethod fun importDaemonFile(path:String,p:Promise)=submit(p){
  require(path.endsWith(".apk",true)){"Select a standalone APK"}
  importFile{f->f.outputStream().use{out->DaemonFileTransfer.copy(DaemonClient(react),path,out,ApkArchivePolicy.storageLimit(f.parentFile!!,ApkArchivePolicy.MAX_APK),::cancelCheck)}}
 }
 @ReactMethod fun importApk(p:Promise)=pick(p){uri->importFile{f->stream(uri).use{input->f.outputStream().use{ApkArchivePolicy.copy(input,it,ApkArchivePolicy.storageLimit(f.parentFile!!,ApkArchivePolicy.MAX_APK),::cancelCheck)}}}}
 @ReactMethod fun installedApps(p:Promise)=submit(p){
  @Suppress("DEPRECATION")
  val apps=react.packageManager.getInstalledApplications(0)
  JSONArray(apps.filter{it.packageName!=react.packageName}.map{JSONObject().put("packageName",it.packageName).put("label",try{it.loadLabel(react.packageManager).toString()}catch(_:Exception){it.packageName})}.sortedBy{it.getString("label").lowercase()}).toString()
 }
 @ReactMethod fun importInstalled(pkg:String,p:Promise)=submit(p){
  require(pkg.length<=256&&pkg!=react.packageName)
  @Suppress("DEPRECATION")
  val app=react.packageManager.getApplicationInfo(pkg,0)
  require(app.splitSourceDirs.isNullOrEmpty()){"Installed app uses split APKs"}
  val src=File(app.sourceDir);require(src.isFile&&src.length() in 1L..ApkArchivePolicy.MAX_APK)
  importFile{f->src.inputStream().use{input->f.outputStream().use{ApkArchivePolicy.copy(input,it,ApkArchivePolicy.storageLimit(f.parentFile!!,ApkArchivePolicy.MAX_APK),::cancelCheck)}}}
 }
 @ReactMethod fun openProject(id:String,p:Promise)=submit(p){current(workspace.dir(id))}
 @ReactMethod fun deleteProject(id:String,p:Promise)=submit(p){check(workspace.dir(id).deleteRecursively()){"Could not delete project"};true}
 private fun commit(d:File,s:JSONObject,e:JSONObject):String{
  val next=workspace.append(s,e);val info=edited(d,next){ApkEditorEngine.info(it)}
  val result=describe(d,next,info);cancelCheck();workspace.save(d,next);runCatching{workspace.cleanBlobs(d,next)};return result
 }
 @ReactMethod fun analyzeRename(id:String,name:String,p:Promise)=submit(p){
  val d=workspace.dir(id);val s=workspace.state(d);stage="Analyzing package rename"
  val old=edited(d,s){a->a.getPackageName()}
  val report=ApkDiagnostics(::cancelCheck)
  val result=report.run("Manifest and resource rename"){edited(d,s){a->ApkRenameEngine.rename(a,name)}}
  if(result==null)ApkCompatibility.diagnostics("Rename blocked",report,listOf("No edits were applied."))
  else ApkCompatibility.rename(old,s.getString("packageName"),name,listOf(result),listOf(workspace.original(d)),::cancelCheck)
 }
 @ReactMethod fun edit(id:String,raw:String,p:Promise)=submit(p){
  require(raw.length<=16384);val d=workspace.dir(id);val e=JSONObject(raw)
  require(e.getString("kind") in setOf("label","versionName","versionCode","package","permissionAdd","permissionRemove","resource","attribute","delete"))
  require(!e.has("blob"));commit(d,workspace.state(d),e)
 }
 private fun checkImage(file:File,path:String){
  val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(file.absolutePath,opts)
  val expected=when(path.substringAfterLast('.').lowercase()){"png"->"image/png";"jpg","jpeg"->"image/jpeg";"webp"->"image/webp";else->error("Unsupported image")}
  require(opts.outMimeType==expected&&opts.outWidth in 1..4096&&opts.outHeight in 1..4096&&opts.outWidth.toLong()*opts.outHeight<=8_388_608L){"Image type or dimensions unsupported"}
  val decoded=BitmapFactory.decodeFile(file.absolutePath)?:error("Image decoding failed");decoded.recycle()
 }
 @ReactMethod fun editFile(id:String,kind:String,path:String,p:Promise)=pick(p){uri->
  require(kind in setOf("icon","replace","add"))
  if(kind!="icon")require(ApkArchivePolicy.asset(path)||kind=="replace"&&ApkArchivePolicy.image(path))
  val d=workspace.dir(id);val s=workspace.state(d);workspace.cleanBlobs(d,s);val (blob,f)=workspace.reserveBlob(d)
  var committed=false
  try{
   stream(uri).use{input->f.outputStream().use{ApkArchivePolicy.copy(input,it,ApkArchivePolicy.MAX_BLOB,::cancelCheck)}}
   require(f.length()>0)
   if(kind=="icon")checkImage(f,"icon.png")else if(ApkArchivePolicy.image(path))checkImage(f,path)
   val result=commit(d,s,JSONObject().put("kind",kind).put("path",path).put("blob",blob));committed=true;result
  }finally{if(!committed)runCatching{workspace.cleanBlobs(d,workspace.state(d))}}
 }
 @ReactMethod fun undo(id:String,redo:Boolean,p:Promise)=submit(p){
  val d=workspace.dir(id);val s=workspace.state(d);val n=s.getInt("cursor")+(if(redo)1 else -1)
  require(n in 0..s.getJSONArray("edits").length()){"Nothing to undo or redo"}
  s.put("cursor",n);val info=edited(d,s){ApkEditorEngine.info(it)};val result=describe(d,s,info);cancelCheck();workspace.save(d,s);result
 }
 @ReactMethod fun browse(id:String,kind:String,path:String,query:String,offset:Double,p:Promise)=submit(p){
  require(offset.isFinite()&&offset in 0.0..200000.0&&offset==offset.toInt().toDouble())
  val d=workspace.dir(id);edited(d,workspace.state(d)){ApkEditorEngine.browse(it,kind,path,query,offset.toInt()).toString()}
 }
 private fun export(uri:Uri,input:java.io.InputStream,limit:Long){input.use{src->checkNotNull(react.contentResolver.openOutputStream(uri,"wt")).use{ApkArchivePolicy.copy(src,it,limit,::cancelCheck)}}}
 @ReactMethod fun extract(id:String,path:String,p:Promise)=pick(p,"application/octet-stream",path.substringAfterLast('/').take(100)){uri->
  require(ApkArchivePolicy.path(path)&&!path.endsWith("/"));val d=workspace.dir(id)
  edited(d,workspace.state(d)){a->val entry=checkNotNull(a.getInputSource(path)){"Entry missing"};export(uri,entry.openStream(),ApkArchivePolicy.MAX_ENTRY);true}
 }
 @ReactMethod fun previewImage(id:String,path:String,p:Promise)=submit(p){
  require(ApkArchivePolicy.image(path)||ApkArchivePolicy.asset(path)&&path.substringAfterLast('.').lowercase() in setOf("png","jpg","jpeg","webp"))
  val d=workspace.dir(id);edited(d,workspace.state(d)){a->
   val entry=checkNotNull(a.getInputSource(path)){"Image entry missing"}
   require(entry.getLength() in 1L..ApkArchivePolicy.MAX_BLOB)
   val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
   entry.openStream().use{BitmapFactory.decodeStream(it,null,bounds)}
   require(bounds.outWidth in 1..8192&&bounds.outHeight in 1..8192&&bounds.outWidth.toLong()*bounds.outHeight<=16_777_216L){"Image dimensions unsupported"}
   var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>512)sample*=2
   val bitmap=entry.openStream().use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}?:error("Image decode failed")
   try{
    cancelCheck();val out=java.io.ByteArrayOutputStream();check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out))
    require(out.size()<=2*ApkArchivePolicy.MIB)
    "data:image/png;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP)
   }finally{bitmap.recycle()}
  }
 }
 @ReactMethod fun selectKey(p:Promise)=pick(p){uri->keyUri=uri;true}
 @ReactMethod fun clearKey(){keyUri=null}
 @ReactMethod fun build(id:String,custom:Boolean,password:String,alias:String,p:Promise)=submit(p){
  require(password.length<=1024&&alias.length<=256)
  val d=workspace.dir(id);val s=workspace.state(d)
  require(d.usableSpace>workspace.original(d).length()*3+256*ApkArchivePolicy.MIB){"Not enough storage for build"}
  val unsigned=File(d,"build-"+UUID.randomUUID()+".apk");val signed=File(d,"sign-"+UUID.randomUUID()+".apk");val pass=password.toCharArray()
  try{
   stage="Rebuilding";val expected=edited(d,s){a->val info=ApkEditorEngine.info(a);ApkEditorEngine.write(a,unsigned);info}
   cancelCheck();stage="Checking alignment";ApkArchivePolicy.validate(unsigned,true,::cancelCheck)
   require(d.usableSpace>unsigned.length()+64*ApkArchivePolicy.MIB){"Insufficient storage for signing"}
   stage="Signing";val key=if(custom)keyUri?:error("Select keystore again")else null
   val bytes=key?.let{uri->val out=java.io.ByteArrayOutputStream();stream(uri).use{ApkArchivePolicy.copy(it,out,2*ApkArchivePolicy.MIB,::cancelCheck)};out.toByteArray()}
   val cert=try{ApkSigningEngine.sign(unsigned,signed,bytes?.inputStream(),pass,alias,expected.optInt("minSdk",1))}finally{bytes?.fill(0)}
   cancelCheck();stage="Verifying output";ApkArchivePolicy.validate(signed,true,::cancelCheck)
   require(ApkArchivePolicy.codeHashes(workspace.original(d),::cancelCheck)==ApkArchivePolicy.codeHashes(signed,::cancelCheck)){"DEX or native library contents changed"}
   val info=ApkEditorEngine.open(signed){ApkEditorEngine.info(it)}
   require(listOf("packageName","versionCode","versionCodeMajor","versionName","label","minSdk","targetSdk").all{info.opt(it)==expected.opt(it)}){"APK metadata mismatch"}
   @Suppress("DEPRECATION")
   val parsed=react.packageManager.getPackageArchiveInfo(signed.absolutePath,PackageManager.GET_ACTIVITIES)?:error("Android could not parse rebuilt APK")
   require(parsed.packageName==expected.getString("packageName")){"Android package mismatch"}
   if(!expected.isNull("versionCode")){
    val expectedVersion=(expected.getInt("versionCodeMajor").toLong() shl 32) or (expected.getInt("versionCode").toLong() and 0xffffffffL)
    @Suppress("DEPRECATION")
    val parsedVersion=if(android.os.Build.VERSION.SDK_INT>=28)parsed.longVersionCode else parsed.versionCode.toLong()
    require(parsedVersion==expectedVersion){"Android version code mismatch"}
   }
   cancelCheck()
   val marker=File(d,"signed.state")
   val markerData=JSONObject().put("revision",fingerprint(s)).put("size",signed.length()).put("sha256",hashFile(signed)).put("certificate",cert)
   cancelCheck();java.io.RandomAccessFile(signed,"rw").use{it.fd.sync()}
   check(!marker.exists()||marker.delete()){"Could not invalidate previous output"}
   check(signed.renameTo(File(d,"signed.apk"))){"Could not publish output"}
   val atomic=android.util.AtomicFile(marker);val stream=atomic.startWrite()
   try{stream.write(markerData.toString().toByteArray(Charsets.UTF_8));atomic.finishWrite(stream)}catch(e:Throwable){atomic.failWrite(stream);throw e}
   JSONObject(describe(d,s,info)).put("certificate",cert).toString()
  }finally{pass.fill('\u0000');unsigned.delete();signed.delete()}
 }
 @ReactMethod fun exportApk(id:String,p:Promise)=pick(p,"application/vnd.android.package-archive","QTools-edited.apk"){uri->
  val d=workspace.dir(id);val f=verified(d,workspace.state(d),true)?:error("Build current revision first")
  export(uri,f.inputStream(),ApkArchivePolicy.MAX_APK);true
 }
 @ReactMethod fun openOutput(id:String,install:Boolean,p:Promise)=submit(p){
  val d=workspace.dir(id);val f=verified(d,workspace.state(d),true)?:error("Build current revision first")
  if(install)check(react.packageManager.canRequestPackageInstalls()){"Allow QTools to install unknown apps in settings"}
  val dir=File(react.cacheDir,"apk_editor_exports").apply{mkdirs()}
  dir.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>24*60*60*1000L}?.forEach{it.delete()}
  require((dir.listFiles()?.size?:0)<4){"Too many recent shares; save to storage instead"}
  require(dir.usableSpace>f.length()+64*ApkArchivePolicy.MIB){"Not enough storage for sharing or installation"}
  val out=File(dir,"QTools-"+UUID.randomUUID()+".apk")
  try{
   f.inputStream().use{input->out.outputStream().use{ApkArchivePolicy.copy(input,it,ApkArchivePolicy.MAX_APK,::cancelCheck)}}
   val uri=FileProvider.getUriForFile(react,react.packageName+".exports",out)
   val intent=if(install)Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")else Intent(Intent.ACTION_SEND).setType("application/vnd.android.package-archive").putExtra(Intent.EXTRA_STREAM,uri)
   intent.clipData=ClipData.newRawUri("Edited APK",uri);intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
   val launch=FutureTask<Boolean>{cancelCheck();(currentActivity?:error("Open QTools first")).startActivity(if(install)intent else Intent.createChooser(intent,"Share edited APK"));true}
   check(main.post(launch));try{launch.get(5,TimeUnit.SECONDS)}finally{launch.cancel(false)}
  }catch(e:Throwable){out.delete();throw e}
 }
 override fun invalidate(){
  closed=true;cancelled.set(true);keyUri=null;react.removeActivityEventListener(events)
  main.post{picker?.promise?.reject("CLOSED","APK Editor closed");picker=null}
  worker.shutdown();super.invalidate()
 }
}
