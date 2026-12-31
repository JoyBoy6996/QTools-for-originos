package com.qtools.originos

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
 init{ctx.addActivityEventListener(object:BaseActivityEventListener(){
  override fun onNewIntent(intent:Intent){if(intent.action==Intent.ACTION_SEND||intent.getBooleanExtra("qtools.openDownloads",false)){ctx.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java).emit("qtools.openDownloads",null)}}
 })}
 override fun getName()="QToolsDownloads"
 private fun run(p:Promise,block:()->Any?){work.execute{try{p.resolve(block())}catch(e:Exception){p.reject("DOWNLOAD",e.message?:"Download operation failed")}}}
 @ReactMethod fun snapshot(p:Promise)=run(p){engine.snapshot()}
 @ReactMethod fun settings(p:Promise)=run(p){engine.settings()}
 @ReactMethod fun configure(concurrent:Int,limit:Double,retries:Int,p:Promise)=run(p){require(limit.isFinite());engine.configure(concurrent,limit.toLong(),retries);true}
 @ReactMethod fun enqueue(url:String,name:String,connections:Int,wifi:Boolean,checksum:String,queued:Boolean,p:Promise)=run(p){
  val id=engine.add(url,name,connections,wifi,checksum,queued)
  if(!queued){try{DownloadService.start(ctx)}catch(e:Exception){engine.action(id,"pause");throw e}};id
 }
 @ReactMethod fun action(id:String,action:String,value:String,p:Promise)=run(p){
  engine.action(id,action,value)
  if(action in listOf("resume","restart")){try{DownloadService.start(ctx)}catch(e:Exception){engine.action(id,"pause");throw e}};true
 }
 @ReactMethod fun all(action:String,p:Promise)=run(p){engine.all(action);if(action=="resume"){try{DownloadService.start(ctx)}catch(e:Exception){engine.all("pause");throw e}};true}
 @ReactMethod fun consumeIncoming(p:Promise){
  UiThreadUtil.runOnUiThread{
   try{
    val intent=currentActivity?.intent
    val shared=if(intent?.action==Intent.ACTION_SEND)intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty() else ""
    val open=intent?.getBooleanExtra("qtools.openDownloads",false)==true
    if(shared.isNotEmpty()||open){intent?.removeExtra(Intent.EXTRA_TEXT);intent?.removeExtra("qtools.openDownloads");p.resolve(shared.ifEmpty{"OPEN"})}else p.resolve("")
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
 @ReactMethod fun open(id:String,share:Boolean,p:Promise)=run(p){
  val value=engine.getUri(id);require(value.isNotEmpty()){"File not available"}
  val uri=Uri.parse(value)
  val mime=ctx.contentResolver.getType(uri)?:"application/octet-stream"
  val intent=if(share)Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri) else Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
  intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  ctx.startActivity(Intent.createChooser(intent,if(share)"Share file" else "Open file").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true
 }
}
