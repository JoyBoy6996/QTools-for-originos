package com.qtools.originos

import android.app.Activity
import android.provider.DocumentsContract
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.facebook.react.bridge.*
import com.facebook.react.modules.core.DeviceEventManagerModule
import java.util.concurrent.Executors

class DownloadModule(private val ctx:ReactApplicationContext):ReactContextBaseJavaModule(ctx){
 private val engine by lazy{DownloadEngine.get(ctx)}
 private val work=Executors.newSingleThreadExecutor()
 private var folderPromise:Promise?=null
 private val folderRequest=41873
 private var browserPromise:Promise?=null
 private val browserRequest=41876
 private var ownsKeepAwake=false
 init{ctx.addActivityEventListener(object:BaseActivityEventListener(){
  override fun onActivityResult(activity:Activity,requestCode:Int,resultCode:Int,data:Intent?){
   if(requestCode==browserRequest){
    val p=browserPromise?:return;browserPromise=null
    val raw=data?.getStringExtra(BrowserHandoff.RESULT)
    if(resultCode!=Activity.RESULT_OK||raw==null){p.resolve("[]");return}
    run(p){BrowserHandoff.register(ctx,raw)}
    return
   }
   if(requestCode!=folderRequest)return
   val p=folderPromise?:return;folderPromise=null
   val uri=data?.data
   if(resultCode!=Activity.RESULT_OK||uri==null){p.resolve(null);return}
   try{require(uri.scheme=="content"&&DocumentsContract.isTreeUri(uri));val flags=(data?.flags?:0) and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION);require((flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)!=0&&(flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0){"Folder must grant read and write access"};ctx.contentResolver.takePersistableUriPermission(uri,flags);p.resolve(uri.toString())}catch(e:Exception){p.reject("DOWNLOAD_FOLDER","Unable to persist folder permission")}
  }
  override fun onNewIntent(intent:Intent){if(intent.action==Intent.ACTION_SEND||intent.getBooleanExtra("qtools.openDownloads",false)){ctx.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java).emit("qtools.openDownloads",null)}}
 })}
 override fun getName()="QToolsDownloads"
 private fun run(p:Promise,block:()->Any?){work.execute{try{p.resolve(block())}catch(e:Exception){p.reject("DOWNLOAD",e.message?:"Download operation failed")}}}
 @ReactMethod fun snapshot(p:Promise)=run(p){engine.snapshot()}
 @ReactMethod fun settings(p:Promise)=run(p){engine.settings()}
 @ReactMethod fun configure(concurrent:Int,limit:Double,retries:Int,autoResume:Boolean,clipboard:Boolean,notifications:Boolean,folder:String,keepAwake:Boolean,p:Promise)=run(p){require(limit.isFinite());engine.configure(concurrent,limit.toLong(),retries,autoResume,clipboard,notifications,folder,keepAwake);DownloadWake.schedule(ctx);true}
 @ReactMethod fun enqueue(url:String,name:String,connections:Int,wifi:Boolean,checksum:String,queued:Boolean,folder:String,limit:Double,scheduledAt:Double,p:Promise)=run(p){
  require(limit.isFinite()&&scheduledAt.isFinite());val id=engine.add(url,name,connections,wifi,checksum,queued,folder,limit.toLong(),scheduledAt.toLong())
  DownloadWake.schedule(ctx)
  if(!queued&&scheduledAt<=System.currentTimeMillis()){try{DownloadService.start(ctx)}catch(e:Exception){engine.action(id,"pause");throw e}};id
 }
 @ReactMethod fun openBrowser(appearance:String,start:String,p:Promise){UiThreadUtil.runOnUiThread{
  try{require(browserPromise==null){"Browser already open"};val activity=currentActivity?:error("Open QTools first");FileThemeSpec.parse(appearance);browserPromise=p;activity.startActivityForResult(Intent(activity,MiniBrowserActivity::class.java).putExtra(FileThemeSpec.EXTRA,appearance).putExtra(BrowserHandoff.START,start),browserRequest)}
  catch(e:Exception){if(browserPromise===p)browserPromise=null;p.reject("DOWNLOAD_BROWSER",e.message?:"Unable to open browser")}
 }}
 @ReactMethod fun discardBrowser(token:String,p:Promise)=run(p){BrowserHandoff.discard(ctx,token);true}
 @ReactMethod fun enqueueBrowser(token:String,url:String,name:String,connections:Int,wifi:Boolean,checksum:String,queued:Boolean,folder:String,limit:Double,scheduledAt:Double,p:Promise)=run(p){
  require(limit.isFinite()&&scheduledAt.isFinite());val item=BrowserHandoff.peek(ctx,token)
  val id=if(item.blobId!=null)engine.importBlob(item,BrowserHandoff.blobFile(ctx,item.blobId),name,checksum,queued,folder,scheduledAt.toLong()) else engine.add(url,name.ifBlank{item.name},connections,wifi,checksum,queued,folder,limit.toLong(),scheduledAt.toLong(),item)
  BrowserHandoff.discard(ctx,token);DownloadWake.schedule(ctx)
  if(!queued&&scheduledAt<=System.currentTimeMillis()){try{DownloadService.start(ctx)}catch(e:Exception){engine.action(id,"pause")}};id
 }
 @ReactMethod fun refreshBrowser(id:String,token:String,p:Promise)=run(p){
  val item=BrowserHandoff.peek(ctx,token);engine.refreshBrowser(id,item);BrowserHandoff.discard(ctx,token);engine.action(id,"resume");DownloadWake.schedule(ctx)
  try{DownloadService.start(ctx)}catch(e:Exception){engine.action(id,"pause")};true
 }
 @ReactMethod fun action(id:String,action:String,value:String,p:Promise)=run(p){
  engine.action(id,action,value);DownloadWake.schedule(ctx)
  if(action in listOf("resume","restart")){try{DownloadService.start(ctx)}catch(e:Exception){engine.action(id,"pause");throw e}};true
 }
 @ReactMethod fun all(action:String,p:Promise)=run(p){engine.all(action);DownloadWake.schedule(ctx);if(action=="resume"){try{DownloadService.start(ctx)}catch(e:Exception){engine.all("pause");throw e}};true}
 @ReactMethod fun keepAwake(enabled:Boolean,p:Promise){UiThreadUtil.runOnUiThread{try{val window=currentActivity?.window;if(window!=null){val flag=android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;if(enabled&&!ownsKeepAwake&&(window.attributes.flags and flag)==0){window.addFlags(flag);ownsKeepAwake=true}else if(!enabled&&ownsKeepAwake){window.clearFlags(flag);ownsKeepAwake=false}};p.resolve(true)}catch(e:Exception){p.reject("DOWNLOAD","Unable to change display setting")}}}
 @ReactMethod fun restore(p:Promise)=run(p){engine.markDue();DownloadWake.schedule(ctx);if(engine.hasReady()&&!DownloadService.active){try{DownloadService.start(ctx)}catch(e:Exception){DownloadWake.notifyReady(ctx)}};true}
 @ReactMethod fun chooseFolder(p:Promise){UiThreadUtil.runOnUiThread{try{require(folderPromise==null){"Folder picker already open"};val activity=currentActivity?:error("Open QTools first");folderPromise=p;activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),folderRequest)}catch(e:Exception){if(folderPromise===p)folderPromise=null;p.reject("DOWNLOAD_FOLDER",e.message)}}}
 @ReactMethod fun folderLabel(folder:String,p:Promise)=run(p){if(folder.isEmpty())"Download/QTools" else runCatching{val uri=Uri.parse(folder);DocumentsContract.getTreeDocumentId(uri).substringAfter(":").ifBlank{"Selected folder"}}.getOrDefault("Selected folder")}
 @ReactMethod fun consumeIncoming(p:Promise){
  UiThreadUtil.runOnUiThread{
   try{
    val intent=currentActivity?.intent
    val raw=if(intent?.action==Intent.ACTION_SEND)intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty() else ""
    val shared=Regex("https?://[^\\s<>]+",RegexOption.IGNORE_CASE).find(raw)?.value.orEmpty()
    val open=intent?.getBooleanExtra("qtools.openDownloads",false)==true
    val resumePaused=intent?.getBooleanExtra("qtools.resumePausedDownloads",false)==true
    if(resumePaused){intent?.removeExtra("qtools.resumePausedDownloads");work.execute{runCatching{engine.all("resume");DownloadService.start(ctx)}}}
    if(shared.isNotEmpty()||open){intent?.removeExtra(Intent.EXTRA_TEXT);intent?.removeExtra("qtools.openDownloads");intent?.removeExtra("qtools.resumeDownloads");p.resolve(shared.ifEmpty{"OPEN"})}else p.resolve("")
   }catch(e:Exception){p.reject("DOWNLOAD","Unable to read shared link")}
  }
 }
 @ReactMethod fun clipboard(p:Promise){
  UiThreadUtil.runOnUiThread{try{val cm=ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager;p.resolve(cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty())}catch(e:Exception){p.resolve("")}}
 }
 @ReactMethod fun copyLink(id:String,p:Promise)=run(p){
  val link=engine.getUrl(id);require(link.isNotEmpty())
  UiThreadUtil.runOnUiThread{val cm=ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager;cm.setPrimaryClip(ClipData.newPlainText("Download URL",link))};true
 }
 @ReactMethod fun openQtoolsFolder(appearance:String,p:Promise){UiThreadUtil.runOnUiThread{try{val activity=currentActivity?:error("Open QTools first");FileThemeSpec.parse(appearance);activity.startActivity(Intent(activity,FileManagerActivity::class.java).putExtra(FileThemeSpec.EXTRA,appearance).putExtra("qtools.downloadFolder",true));p.resolve(true)}catch(e:Exception){p.reject("DOWNLOAD_FOLDER",e.message)}}}
 @ReactMethod fun openFolder(folder:String,p:Promise)=run(p){val initial=if(folder.isEmpty())Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2FQTools") else DocumentsContract.buildDocumentUriUsingTree(Uri.parse(folder),DocumentsContract.getTreeDocumentId(Uri.parse(folder)));val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(DocumentsContract.EXTRA_INITIAL_URI,initial).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);ctx.startActivity(intent);true}
 @ReactMethod fun open(id:String,share:Boolean,p:Promise)=run(p){
  val value=engine.getUri(id);require(value.isNotEmpty()){"File not available"}
  val uri=Uri.parse(value)
  val mime=ctx.contentResolver.getType(uri)?:"application/octet-stream"
  val intent=if(share)Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri) else Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
  intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  ctx.startActivity(Intent.createChooser(intent,if(share)"Share file" else "Open file").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true
 }
}
