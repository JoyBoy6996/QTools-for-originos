package com.qtools.originos

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Private multi-module workspace. Never grants shell privilege or executes imported code. */
class ApkSetModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
 override fun getName()="QToolsApkSet"
 private val ws=ApkWorkspace(react,true)
 private val worker=Executors.newSingleThreadExecutor()
 private val main=Handler(Looper.getMainLooper())
 private val busy=AtomicBoolean(false)
 private val cancelled=AtomicBoolean(false)
 @Volatile private var closed=false
 @Volatile private var stage=""
 @Volatile private var keyUri:Uri?=null
 private data class Pick(val code:Int,val p:Promise,val work:(List<Uri>)->Any?)
 private companion object{val codes=java.util.concurrent.atomic.AtomicInteger(0x6000)}
 @Volatile private var pending:Pick?=null
 private fun checkCancel(){check(!closed&&!cancelled.get()&&!Thread.currentThread().isInterrupted){"Operation cancelled"}}
 private fun submit(p:Promise,work:()->Any?){
  if(closed||pending!=null||!busy.compareAndSet(false,true)){p.reject("BUSY","APK set editor is busy");return}
  if(!ApkEditorGate.enter()){busy.set(false);p.reject("BUSY","Another APK editor operation is still running");return}
  cancelled.set(false)
  try{worker.execute{
   var result:Any?=null;var failure:Throwable?=null
   try{checkCancel();result=work()}
   catch(e:OutOfMemoryError){failure=IllegalStateException("APK set exceeds available memory")}
   catch(e:StackOverflowError){failure=IllegalStateException("Unsupported resource nesting")}
   catch(e:Exception){failure=e}
   finally{stage="";ApkEditorGate.leave();busy.set(false)}
   val e=failure;if(e!=null)p.reject("APK_SET",e.message?:e.javaClass.simpleName,e)else p.resolve(result)
  }}catch(e:Exception){ApkEditorGate.leave();busy.set(false);p.reject("APK_SET",e)}
 }
 private fun pick(p:Promise,multiple:Boolean=false,name:String?=null,mime:String="*/*",work:(List<Uri>)->Any?){
  main.post{
   if(closed||pending!=null||busy.get()){p.reject("BUSY","APK set editor is busy");return@post}
   try{
    val activity=currentActivity?:error("Open QTools first")
    val intent=if(name==null)Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple)
     else Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).putExtra(Intent.EXTRA_TITLE,name)
    intent.addCategory(Intent.CATEGORY_OPENABLE)
    val code=codes.getAndUpdate{if(it>=0x6fff)0x6000 else it+1}
    pending=Pick(code,p,work);activity.startActivityForResult(intent,code)
   }catch(e:Exception){pending=null;p.reject("APK_PICKER",e)}
  }
 }
 private val events=object:BaseActivityEventListener(){
  override fun onActivityResult(activity:Activity,requestCode:Int,resultCode:Int,data:Intent?){
   val pick=pending?:return;if(pick.code!=requestCode)return;pending=null
   if(resultCode!=Activity.RESULT_OK){pick.p.resolve(null);return}
   val clip=data?.clipData
   val uris=if(clip!=null)(0 until clip.itemCount).mapNotNull{clip.getItemAt(it).uri}else listOfNotNull(data?.data)
   if(uris.isEmpty()||uris.size>ApkSetValidator.MAX_PARTS||uris.distinct().size!=uris.size||uris.any{it.scheme!="content"}){pick.p.reject("APK_PICKER","Invalid file selection");return}
   submit(pick.p){pick.work(uris)}
  }
 }
 override fun initialize(){super.initialize();react.addActivityEventListener(events)}
 private fun stream(uri:Uri)=checkNotNull(react.contentResolver.openInputStream(uri)){"Selected document unavailable"}
 private fun one(uris:List<Uri>)=uris.singleOrNull()?:error("Select exactly one file")
 private fun arr(s:JSONObject,key:String):List<JSONObject>{val a=s.getJSONArray(key);return (0 until a.length()).map{a.getJSONObject(it)}}
 private fun parts(d:File,s:JSONObject)=arr(s,"parts").map{part->ApkSetImporter.part(d,part.getInt("index"))}
 private fun baseIndex(s:JSONObject)=arr(s,"parts").single{it.getString("name").isEmpty()}.getInt("index")
 private fun editTargets(s:JSONObject,e:JSONObject):List<Int>{
  val kind=e.getString("kind")
  val all=arr(s,"parts").map{it.getInt("index")}
  if(kind in setOf("package","versionCode"))return all
  val index=e.getInt("module");require(index in all){"Invalid module"}
  if(kind in setOf("label","icon","versionName"))require(index==baseIndex(s)){"Edit app identity on the base module"}
  return listOf(index)
 }
 private fun <T> edited(d:File,s:JSONObject,i:Int,work:(com.reandroid.apk.ApkModule)->T):T{
  require(arr(s,"parts").any{it.getInt("index")==i})
  return ApkEditorEngine.openPart(ApkSetImporter.part(d,i),true){a->
   for(e in ws.active(s)){checkCancel();if(i in editTargets(s,e))try{ApkEditorEngine.apply(a,e){ws.blob(d,it)}}catch(ex:Exception){val part=arr(s,"parts").single{it.getInt("index")==i};throw IllegalArgumentException(part.getString("name").ifBlank{"base.apk"}+": "+(ex.message?:"Edit failed"),ex)}}
   checkCancel();work(a)
  }
 }
 private fun digest(file:File):String{
  val hash=MessageDigest.getInstance("SHA-256");val buf=ByteArray(65536)
  file.inputStream().use{src->while(true){checkCancel();val n=src.read(buf);if(n<0)break;if(n>0)hash.update(buf,0,n)}}
  return hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
 }
 private fun revision(s:JSONObject)=MessageDigest.getInstance("SHA-256").digest(s.toString().toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
 private fun marker(d:File,s:JSONObject):JSONObject?{
  val f=File(d,"output.json")
  return try{if(f.length()>128*1024||File(d,"output.json.bak").length()>128*1024)return null;val bytes=android.util.AtomicFile(f).readFully();require(bytes.size<=128*1024);JSONObject(String(bytes,Charsets.UTF_8)).takeIf{it.getString("revision")==revision(s)&&ApkWorkspace.ID.matches(it.getString("id"))}}catch(_:Exception){null}
 }
 private fun output(d:File,s:JSONObject,strict:Boolean):Pair<JSONObject,List<File>>?{
  val m=marker(d,s)?:return null
  val dir=File(d,"output-"+m.getString("id"));val rows=arr(m,"files")
  if(rows.size !in 1..ApkSetValidator.MAX_PARTS)return null
  val fs=rows.mapIndexed{i,row->File(dir,"part-$i.apk").also{
   if(!it.isFile||it.length()!=row.getLong("bytes"))return null
   if(strict)check(digest(it)==row.getString("sha256")){"Output changed; rebuild APK set"}
  }}
  return m to fs
 }
 private fun describe(d:File,s:JSONObject):String{
  val base=edited(d,s,baseIndex(s)){ApkEditorEngine.info(it)}
  val result=output(d,s,false)?.first
  val oldWarnings=s.getJSONArray("warnings");val warnings=JSONArray()
  for(i in 0 until oldWarnings.length()){val w=oldWarnings.getString(i);warnings.put(if(w=="Feature modules are preserved in split output. AntiSplit currently accepts configuration-only sets.")"Feature modules may be merged when manifest, resources and executable content checks pass." else w)}
  return base.put("id",d.name).put("bytes",s.getLong("bytes")).put("parts",s.getJSONArray("parts")).put("warnings",warnings)
   .put("extras",s.getJSONArray("extras")).put("ignored",s.optInt("ignored")).put("cursor",s.getInt("cursor")).put("history",s.getJSONArray("edits").length())
   .put("changes",JSONArray(ws.active(s).map{it.getString("kind")+(if(it.has("module"))" · module "+it.getInt("module")else "")}))
   .put("output",result?:JSONObject.NULL).toString()
 }
 private fun importSet(load:(File)->ApkSetImporter.Input):String{
  val d=ws.create();var complete=false
  try{
   stage="Copying APK set";val input=load(d);checkCancel()
   stage="Validating signatures and dependencies";val info=ApkSetValidator.inspect(input.files,::checkCancel)
   val baseInfo=ApkEditorEngine.openPart(info.base.file,true){ApkEditorEngine.info(it)}
   val partRows=JSONArray(info.parts.map{p->p.json().put("index",input.files.indexOf(p.file))})
   val s=JSONObject().put("label",baseInfo.getString("label")).put("packageName",info.base.pkg)
    .put("bytes",input.files.sumOf{it.length()}).put("parts",partRows).put("extras",input.extras).put("ignored",input.ignored)
    .put("warnings",JSONArray(info.warnings)).put("signer",info.signer).put("edits",JSONArray()).put("cursor",0)
   val result=describe(d,s);checkCancel();ws.save(d,s);complete=true;return result
  }finally{if(!complete)d.deleteRecursively()}
 }
 @ReactMethod fun projects(p:Promise)=submit(p){ws.cleanup();ws.list().toString()}
 @ReactMethod fun status(p:Promise){p.resolve(stage)}
 @ReactMethod fun cancel(){cancelled.set(true);main.post{pending?.p?.resolve(null);pending=null}}
 @ReactMethod fun openProject(id:String,p:Promise)=submit(p){val d=ws.dir(id);describe(d,ws.state(d))}
 @ReactMethod fun deleteProject(id:String,p:Promise)=submit(p){check(ws.dir(id).deleteRecursively());true}
 @ReactMethod fun importFiles(p:Promise)=pick(p,multiple=true){uris->importSet{d->ApkSetImporter.copyFiles(d,uris.map{uri->{stream(uri)}},::checkCancel)}}
 @ReactMethod fun importDaemonArchive(path:String,p:Promise)=submit(p){
  require(path.substringAfterLast('.').lowercase() in setOf("apks","xapk","apkm")){"Select an APK set archive"}
  importSet{d->
   val container=File(d,"container.tmp")
   try{container.outputStream().use{out->DaemonFileTransfer.copy(DaemonClient(react),path,out,ApkArchivePolicy.storageLimit(d,ApkSetValidator.MAX_SET),::checkCancel)};ApkSetImporter.unpack(container,d,::checkCancel)}
   finally{container.delete()}
  }
 }
 @ReactMethod fun importArchive(p:Promise)=pick(p){uris->importSet{d->
  val container=File(d,"container.tmp")
  try{stream(one(uris)).use{src->container.outputStream().use{ApkArchivePolicy.copy(src,it,ApkArchivePolicy.storageLimit(d,ApkSetValidator.MAX_SET),::checkCancel)}};ApkSetImporter.unpack(container,d,::checkCancel)}
  finally{container.delete()}
 }}
 @ReactMethod fun installedApps(p:Promise)=submit(p){
  @Suppress("DEPRECATION")
  val apps=react.packageManager.getInstalledApplications(0)
  JSONArray(apps.filter{it.packageName!=react.packageName&&!it.splitSourceDirs.isNullOrEmpty()}.map{JSONObject().put("packageName",it.packageName).put("label",try{it.loadLabel(react.packageManager).toString()}catch(_:Exception){it.packageName})}.sortedBy{it.getString("label").lowercase()}).toString()
 }
 @ReactMethod fun importInstalled(pkg:String,p:Promise)=submit(p){
  require(pkg.length<=256&&pkg!=react.packageName)
  @Suppress("DEPRECATION")
  val app=react.packageManager.getApplicationInfo(pkg,0)
  val paths=listOf(app.sourceDir)+app.splitSourceDirs.orEmpty()
  require(paths.size>1){"Application does not have split APKs"}
  importSet{d->ApkSetImporter.copyFiles(d,paths.map{path->{File(path).inputStream()}},::checkCancel)}
 }
 private fun validateEdits(d:File,s:JSONObject){
  val meta=arr(s,"parts").map{row->val i=row.getInt("index");edited(d,s,i){a->ApkSetValidator.read(ApkSetImporter.part(d,i),a)}}
  ApkSetValidator.validateParts(meta)
  if(ws.active(s).any{it.getString("kind")=="package"}){
   val all=HashSet<String>()
   for(row in arr(s,"parts"))edited(d,s,row.getInt("index")){a->for(authority in ApkRenameEngine.declaredAuthorities(a))require(all.add(authority)){"Provider authority appears in multiple modules: $authority"}}
  }
 }
 private fun commit(d:File,s:JSONObject,e:JSONObject):String{
  val next=ws.append(s,e);validateEdits(d,next)
  val result=describe(d,next);checkCancel();ws.save(d,next);runCatching{ws.cleanBlobs(d,next)};return result
 }
 @ReactMethod fun analyzeRename(id:String,name:String,p:Promise)=submit(p){
  val d=ws.dir(id);val s=ws.state(d);stage="Analyzing package rename"
  val old=edited(d,s,baseIndex(s)){a->a.getPackageName()}
  val report=ApkDiagnostics(::checkCancel)
  val results=arr(s,"parts").mapNotNull{row->
   val index=row.getInt("index");report.run("Rename: "+row.getString("name").ifBlank{"base.apk"}){
    edited(d,s,index){a->ApkRenameEngine.rename(a,name)}
   }
  }
  if(!report.blocked)report.run("Coordinated identity and authority checks"){
   val preview=ws.append(s,JSONObject().put("kind","package").put("value",name).put("module",baseIndex(s)).put("consent",true))
   validateEdits(d,preview)
  }
  if(report.blocked)ApkCompatibility.diagnostics("Rename blocked",report,listOf("No edits were applied."))
  else ApkCompatibility.rename(old,s.getString("packageName"),name,results,parts(d,s),::checkCancel)
 }
 @ReactMethod fun analyzeMerge(id:String,p:Promise)=submit(p){
  val d=ws.dir(id);val s=ws.state(d)
  val report=ApkDiagnostics(::checkCancel)
  val storage=report.run("Free storage"){require(d.usableSpace>s.getLong("bytes")*3+256*ApkArchivePolicy.MIB){"Insufficient storage for dry run"}}
  if(storage==null)return@submit ApkCompatibility.diagnostics("Merge compatibility",report,listOf("Free storage and retry."))
  val tmp=File(d,"build-"+UUID.randomUUID());check(tmp.mkdir())
  try{
   val rows=arr(s,"parts");val unsigned=rows.mapIndexedNotNull{i,row->
    checkCancel();stage="Analyzing module "+(i+1)+"/"+rows.size
    report.run("Rebuild: "+row.getString("name").ifBlank{"base.apk"}){
     val f=File(tmp,"unsigned-$i.apk")
     edited(d,s,row.getInt("index")){a->ApkEditorEngine.write(a,f)}
     ApkArchivePolicy.validate(f,true,::checkCancel)
     require(ApkArchivePolicy.codeHashes(ApkSetImporter.part(d,row.getInt("index")),::checkCancel)==ApkArchivePolicy.codeHashes(f,::checkCancel)){"Executable contents changed"}
     f
    }
   }
   stage="Checking merge conflicts"
   if(!report.blocked)ApkMergeEngine.diagnose(unsigned,tmp,::checkCancel,report)
   else report.skip("Cross-module checks","One or more modules could not be rebuilt")
   val out=File(tmp,"merged.apk")
   if(!report.blocked){
    stage="Verifying unsigned dry run"
    report.run("Rebuild and output verification"){ApkMergeEngine.merge(unsigned,out,::checkCancel)}
   }else report.skip("Rebuild and output verification","Resolve blocking issues first")
   ApkCompatibility.diagnostics("Merge compatibility",report,listOf("Only supplied APK modules are included. Missing on-demand features may not be detectable.","Signing, installation and runtime behavior still require verification."))
  }finally{tmp.deleteRecursively()}
 }
 @ReactMethod fun edit(id:String,raw:String,p:Promise)=submit(p){
  require(raw.length<=16384);val d=ws.dir(id);val e=JSONObject(raw)
  require(e.getString("kind") in setOf("label","versionName","versionCode","package","permissionAdd","permissionRemove","resource","attribute","delete")&&!e.has("blob"))
  commit(d,ws.state(d),e)
 }
 private fun checkImage(f:File,path:String){
  val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(f.absolutePath,opts)
  val expected=when(path.substringAfterLast('.').lowercase()){"png"->"image/png";"jpg","jpeg"->"image/jpeg";"webp"->"image/webp";else->error("Unsupported image")}
  require(opts.outMimeType==expected&&opts.outWidth in 1..4096&&opts.outHeight in 1..4096&&opts.outWidth.toLong()*opts.outHeight<=8_388_608L){"Unsupported image"}
  val bitmap=BitmapFactory.decodeFile(f.absolutePath)?:error("Image decode failed");bitmap.recycle()
 }
 @ReactMethod fun editFile(id:String,index:Int,kind:String,path:String,p:Promise)=pick(p){uris->
  require(kind in setOf("icon","replace","add"))
  if(kind!="icon")require(ApkArchivePolicy.asset(path)||kind=="replace"&&ApkArchivePolicy.image(path))
  val d=ws.dir(id);val s=ws.state(d);ws.cleanBlobs(d,s);val (blob,f)=ws.reserveBlob(d)
  try{
   stream(one(uris)).use{src->f.outputStream().use{ApkArchivePolicy.copy(src,it,ApkArchivePolicy.MAX_BLOB,::checkCancel)}}
   require(f.length()>0)
   if(kind=="icon")checkImage(f,"icon.png")else if(ApkArchivePolicy.image(path))checkImage(f,path)
   commit(d,s,JSONObject().put("kind",kind).put("path",path).put("blob",blob).put("module",index))
  }finally{runCatching{ws.cleanBlobs(d,ws.state(d))}}
 }
 @ReactMethod fun undo(id:String,redo:Boolean,p:Promise)=submit(p){
  val d=ws.dir(id);val s=ws.state(d);val n=s.getInt("cursor")+(if(redo)1 else -1)
  require(n in 0..s.getJSONArray("edits").length());s.put("cursor",n)
  validateEdits(d,s);val result=describe(d,s);checkCancel();ws.save(d,s);result
 }
 @ReactMethod fun moduleInfo(id:String,index:Int,p:Promise)=submit(p){val d=ws.dir(id);edited(d,ws.state(d),index){ApkEditorEngine.info(it).toString()}}
 @ReactMethod fun browse(id:String,index:Int,kind:String,path:String,q:String,offset:Double,p:Promise)=submit(p){
  require(offset.isFinite()&&offset in 0.0..200000.0&&offset==offset.toInt().toDouble())
  val d=ws.dir(id);edited(d,ws.state(d),index){ApkEditorEngine.browse(it,kind,path,q,offset.toInt()).toString()}
 }
 private fun save(uri:Uri,work:(OutputStream)->Unit){checkCancel();checkNotNull(react.contentResolver.openOutputStream(uri,"wt")).use(work)}
 @ReactMethod fun extract(id:String,index:Int,path:String,p:Promise)=pick(p,name=path.substringAfterLast('/').take(100),mime="application/octet-stream"){uris->
  require(ApkArchivePolicy.path(path)&&!path.endsWith("/"));val d=ws.dir(id)
  edited(d,ws.state(d),index){a->val src=checkNotNull(a.getInputSource(path));save(one(uris)){out->src.openStream().use{ApkArchivePolicy.copy(it,out,ApkArchivePolicy.MAX_ENTRY,::checkCancel)}};true}
 }
 @ReactMethod fun previewImage(id:String,index:Int,path:String,p:Promise)=submit(p){
  require(ApkArchivePolicy.image(path)||ApkArchivePolicy.asset(path)&&path.substringAfterLast('.').lowercase() in setOf("png","jpg","jpeg","webp"))
  val d=ws.dir(id);edited(d,ws.state(d),index){a->
   val entry=checkNotNull(a.getInputSource(path));require(entry.getLength() in 1L..ApkArchivePolicy.MAX_BLOB)
   val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};entry.openStream().use{BitmapFactory.decodeStream(it,null,bounds)}
   require(bounds.outWidth in 1..8192&&bounds.outHeight in 1..8192&&bounds.outWidth.toLong()*bounds.outHeight<=16_777_216L)
   var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>512)sample*=2
   val bitmap=entry.openStream().use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}?:error("Image decode failed")
   try{checkCancel();val out=java.io.ByteArrayOutputStream();check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));require(out.size()<=2*ApkArchivePolicy.MIB);"data:image/png;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP)}finally{bitmap.recycle()}
  }
 }
 @ReactMethod fun selectKey(p:Promise)=pick(p){uris->keyUri=one(uris);true}
 @ReactMethod fun clearKey(){keyUri=null}
 @ReactMethod fun build(id:String,merge:Boolean,custom:Boolean,password:String,alias:String,p:Promise)=submit(p){
  require(password.length<=1024&&alias.length<=256)
  val d=ws.dir(id);val s=ws.state(d);require(d.usableSpace>s.getLong("bytes")*3+256*ApkArchivePolicy.MIB){"Insufficient storage for build"}
  val uid=UUID.randomUUID().toString();val tmp=File(d,"build-"+uid);check(tmp.mkdir())
  val pass=password.toCharArray()
  var keyBytes:ByteArray?=null
  var published:File?=null;var committed=false
  try{
   if(custom){val uri=keyUri?:error("Select keystore again");val b=java.io.ByteArrayOutputStream();stream(uri).use{ApkArchivePolicy.copy(it,b,2*ApkArchivePolicy.MIB,::checkCancel)};keyBytes=b.toByteArray()}
   val rows=arr(s,"parts");val unsigned=rows.mapIndexed{i,row->
    checkCancel();stage="Rebuilding "+(i+1)+"/"+rows.size
    val index=row.getInt("index");val f=File(tmp,"unsigned-$i.apk")
    edited(d,s,index){a->ApkEditorEngine.write(a,f)}
    require(ApkArchivePolicy.codeHashes(ApkSetImporter.part(d,index),::checkCancel)==ApkArchivePolicy.codeHashes(f,::checkCancel)){"Executable contents changed"}
    f
   }
   val expected=ApkSetValidator.inspect(unsigned,::checkCancel,aligned=true,verify=false)
   ApkSetValidator.resourceIdentities(unsigned,::checkCancel)
   val toSign=if(merge){stage="Merging APKs";val f=File(tmp,"merged.apk");ApkMergeEngine.merge(unsigned,f,::checkCancel);listOf(f)}else unsigned
   require(d.usableSpace>toSign.sumOf{it.length()}+64*ApkArchivePolicy.MIB){"Insufficient storage for signing"}
   val min=expected.base.min?:1;val certificates=mutableListOf<String>()
   val outputs=toSign.mapIndexed{i,f->
    checkCancel();stage="Signing "+(i+1)+"/"+toSign.size
    val out=File(tmp,"part-$i.apk")
    certificates.add(ApkSigningEngine.sign(f,out,keyBytes?.inputStream(),pass,alias,min,true))
    require(ApkArchivePolicy.codeHashes(f,::checkCancel)==ApkArchivePolicy.codeHashes(out,::checkCancel)){"Signed executable contents changed"}
    out
   }
   require(certificates.distinct().size==1){"Output signing keys differ"}
   stage="Verifying complete output";val verified=ApkSetValidator.inspect(outputs,::checkCancel,aligned=true)
   require(verified.signer==certificates.first()){"Signer mismatch"}
   require(verified.base.pkg==expected.base.pkg&&verified.base.low==expected.base.low&&verified.base.high==expected.base.high)
   if(merge)require(verified.parts.size==1)else{
    require(verified.parts.map{it.name}==expected.parts.map{it.name}){"Split names changed"}
    require(verified.parts.map{it.copy(file=expected.base.file)}==expected.parts.map{it.copy(file=expected.base.file)}){"Signed split metadata changed"}
   }
   @Suppress("DEPRECATION")
   val parsed=react.packageManager.getPackageArchiveInfo(verified.base.file.absolutePath,0)
   require(parsed!=null&&parsed.packageName==verified.base.pkg){"Android could not parse rebuilt base"}
   val version=(verified.base.high.toLong() shl 32) or (verified.base.low.toLong() and 0xffffffffL)
   require(parsed.longVersionCode==version){"Android version mismatch"}
   val outRows=JSONArray(outputs.map{f->JSONObject().put("bytes",f.length()).put("sha256",digest(f)).put("name",ApkSetValidator.metadata(f).name)})
   tmp.listFiles()?.filter{it !in outputs}?.forEach{it.delete()}
   outputs.forEach{java.io.RandomAccessFile(it,"rw").use{r->r.fd.sync()}}
   val dest=File(d,"output-"+uid);checkCancel();check(tmp.renameTo(dest)){"Could not publish output"};published=dest
   val record=JSONObject().put("id",uid).put("revision",revision(s)).put("merge",merge).put("files",outRows).put("certificate",certificates.first())
   val atomic=android.util.AtomicFile(File(d,"output.json"));val out=atomic.startWrite()
   try{out.write(record.toString().toByteArray(Charsets.UTF_8));atomic.finishWrite(out)}catch(e:Throwable){atomic.failWrite(out);throw e}
   committed=true;d.listFiles()?.filter{it.name.startsWith("output-")&&it!=dest}?.forEach{it.deleteRecursively()}
   describe(d,s)
  }finally{pass.fill('\u0000');keyBytes?.fill(0);tmp.deleteRecursively();if(!committed)published?.deleteRecursively()}
 }
 private fun zip(out:OutputStream,items:List<Pair<String,File>>){
  ZipOutputStream(out).use{z->
   z.setLevel(0)
   require(items.sumOf{it.second.length()}<=ApkSetValidator.MAX_SET){"Output container exceeds size limit"}
   for((name,f) in items){checkCancel();require(ApkArchivePolicy.path(name));z.putNextEntry(ZipEntry(name));f.inputStream().use{src->require(ApkArchivePolicy.copy(src,z,f.length(),::checkCancel)==f.length()){"Output changed during export"}};z.closeEntry()}
  }
 }
 @ReactMethod fun exportOutput(id:String,merge:Boolean,p:Promise)=pick(p,name=if(merge)"QTools-merged.apk" else "QTools-edited.apks",mime=if(merge)"application/vnd.android.package-archive" else "application/zip"){uris->
  val d=ws.dir(id);val (m,fs)=output(d,ws.state(d),true)?:error("Build this revision first")
  require(m.getBoolean("merge")==merge){"Output format changed"}
  save(one(uris)){out->if(merge)fs.single().inputStream().use{ApkArchivePolicy.copy(it,out,ApkSetValidator.MAX_PART,::checkCancel)}else zip(out,fs.mapIndexed{i,f->(if(arr(m,"files")[i].getString("name").isEmpty())"base.apk" else "split-$i.apk") to f})};true
 }
 @ReactMethod fun exportExtras(id:String,p:Promise)=pick(p,name="QTools-expansion-files.zip",mime="application/zip"){uris->
  val d=ws.dir(id);val extras=arr(ws.state(d),"extras");require(extras.isNotEmpty())
  save(one(uris)){out->zip(out,extras.mapIndexed{i,e->e.getString("name") to ApkSetImporter.extra(d,i)})};true
 }
 @ReactMethod fun share(id:String,p:Promise)=submit(p){
  val d=ws.dir(id);val (m,fs)=output(d,ws.state(d),true)?:error("Build this revision first")
  val merge=m.getBoolean("merge")
  val dir=File(react.cacheDir,"apk_editor_exports").apply{mkdirs()}
  dir.listFiles()?.filter{it.isFile&&it.name.startsWith("Set-")&&System.currentTimeMillis()-it.lastModified()>24*60*60*1000L}?.forEach{it.delete()}
  require((dir.listFiles()?.count{it.isFile&&it.name.startsWith("Set-")}?:0)<4){"Too many recent shares; save to storage instead"}
  require(dir.usableSpace>fs.sumOf{it.length()}+32*ApkArchivePolicy.MIB){"Insufficient storage for sharing"}
  val out=File(dir,"Set-"+UUID.randomUUID()+if(merge)".apk" else ".apks")
  try{
   out.outputStream().use{dest->if(merge)fs.single().inputStream().use{ApkArchivePolicy.copy(it,dest,ApkSetValidator.MAX_PART,::checkCancel)}else zip(dest,fs.mapIndexed{i,f->(if(arr(m,"files")[i].getString("name").isEmpty())"base.apk" else "split-$i.apk") to f})}
   val uri=FileProvider.getUriForFile(react,react.packageName+".exports",out)
   val intent=Intent(Intent.ACTION_SEND).setType(if(merge)"application/vnd.android.package-archive" else "application/zip").putExtra(Intent.EXTRA_STREAM,uri)
   intent.clipData=android.content.ClipData.newRawUri("Edited APKs",uri);intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
   val launch=java.util.concurrent.FutureTask<Boolean>{checkCancel();(currentActivity?:error("Open QTools first")).startActivity(Intent.createChooser(intent,"Share APK output"));true}
   check(main.post(launch));try{launch.get(5,java.util.concurrent.TimeUnit.SECONDS)}finally{launch.cancel(false)}
  }catch(e:Throwable){out.delete();throw e}
 }
 @ReactMethod fun continueInstall(requestId:String,p:Promise){
  main.post{try{check(!closed);val intent=ToolInstaller.confirmation(react,requestId);(currentActivity?:error("Open QTools first")).startActivity(intent);p.resolve(true)}catch(e:Exception){p.reject("INSTALL",e)}}
 }
 @ReactMethod fun cancelInstall(requestId:String,p:Promise)=submit(p){ToolInstaller.cancel(react,requestId)}
 @ReactMethod fun install(id:String,p:Promise)=submit(p){
  val d=ws.dir(id);val (_,fs)=output(d,ws.state(d),true)?:error("Build this revision first")
  require(react.cacheDir.usableSpace>fs.sumOf{it.length()}*2+32*ApkArchivePolicy.MIB){"Insufficient storage for installer"}
  val dir=File(react.cacheDir,"apk_editor_exports/set-"+UUID.randomUUID());check(dir.mkdirs())
  try{
   val uris=fs.mapIndexed{i,f->val copy=File(dir,"part-$i.apk");f.inputStream().use{src->copy.outputStream().use{ApkArchivePolicy.copy(src,it,ApkSetValidator.MAX_PART,::checkCancel)}};FileProvider.getUriForFile(react,react.packageName+".exports",copy)}
   checkCancel();ToolInstaller.install(react,uris)
  }finally{dir.deleteRecursively()}
 }
 override fun invalidate(){closed=true;cancelled.set(true);keyUri=null;react.removeActivityEventListener(events);main.post{pending?.p?.reject("CLOSED","APK set editor closed");pending=null};worker.shutdown();super.invalidate()}
}
