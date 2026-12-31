package com.qtools.originos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray

class DownloadService:Service(){
 companion object {
  private const val CHANNEL="qtools_downloads"
  private const val NOTICE=41871
  private const val PAUSED_NOTICE=41874
  @Volatile var active=false
   private set
  fun start(context:Context){ContextCompat.startForegroundService(context,Intent(context,DownloadService::class.java))}
 }
 private lateinit var thread:HandlerThread
 private lateinit var handler:Handler
 private val main=Handler(Looper.getMainLooper())
 private val engine by lazy{DownloadEngine.get(this)}
 private val manager by lazy{getSystemService(NotificationManager::class.java)}
 private val lastStates=mutableMapOf<String,String>()
 @Volatile private var latestStartId=0
 @Volatile private var destroyed=false
 private val poll=object:Runnable{
  override fun run(){
   if(destroyed)return
   val startId=latestStartId
   try{
    val ready=engine.tick();reportTerminal()
    if(!ready){
     DownloadWake.schedule(this@DownloadService)
     pausedNotice()
     main.post{if(!destroyed&&latestStartId==startId&&stopSelfResult(startId))stopForeground(STOP_FOREGROUND_REMOVE)}
     return
    }
    runCatching{manager.notify(NOTICE,notice())}
   }catch(e:Exception){runCatching{engine.stopActive()};main.post{if(!destroyed&&latestStartId==startId&&stopSelfResult(startId))stopForeground(STOP_FOREGROUND_REMOVE)};return}
   if(!destroyed)handler.postDelayed(this,1000)
  }
 }
 override fun onCreate(){
  super.onCreate();active=true
  if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(NotificationChannel(CHANNEL,"Downloads",NotificationManager.IMPORTANCE_LOW))
  thread=HandlerThread("QToolsDownloadControl").apply{start()};handler=Handler(thread.looper)
 }
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  latestStartId=startId
  // Meet Android's startForeground deadline without opening the journal or touching storage.
  startForeground(NOTICE,baseNotice("Preparing downloads",0,true))
  manager.cancel(PAUSED_NOTICE)
  handler.post{
   if(destroyed)return@post
   try{
    if(lastStates.isEmpty())reportTerminal(false)
    when(intent?.action){"pause"->engine.all("pause");"resume"->engine.all("resume");"cancel"->intent?.getStringExtra("id")?.let{engine.action(it,"cancel")};else->if(intent!=null)engine.promoteManual()}
    DownloadWake.schedule(this)
    handler.removeCallbacks(poll);handler.post(poll)
   }catch(e:Exception){main.post{if(!destroyed&&latestStartId==startId&&stopSelfResult(startId))stopForeground(STOP_FOREGROUND_REMOVE)}}
  }
  return START_STICKY
 }
 private fun openIntent()=PendingIntent.getActivity(this,991,Intent(this,MainActivity::class.java).putExtra("qtools.openDownloads",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
 private fun reportTerminal(notify:Boolean=true){
  val rows=JSONArray(engine.snapshot())
  for(i in 0 until rows.length()){
   val row=rows.getJSONObject(i);val id=row.getString("id");val state=row.getString("state")
   val prior=lastStates.put(id,state)
   if(notify&&engine.notificationsEnabled()&&prior!=null&&prior!=state&&state in listOf("completed","failed")){
    runCatching{manager.notify(id.hashCode(),NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
      .setContentTitle(if(state=="completed")"Download complete" else "Download failed")
      .setContentText(row.optString("name").ifBlank{"Download"}).setContentIntent(openIntent()).setAutoCancel(true).build())}
   }
  }
 }
 private fun pausedNotice(){
  if(!engine.notificationsEnabled())return
  val rows=JSONArray(engine.snapshot());if((0 until rows.length()).none{rows.getJSONObject(it).optString("state")=="paused"})return
  val resume=PendingIntent.getActivity(this,993,Intent(this,MainActivity::class.java).putExtra("qtools.openDownloads",true).putExtra("qtools.resumePausedDownloads",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  runCatching{manager.notify(PAUSED_NOTICE,NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Downloads paused").setContentText("Resume selected downloads from QTools").setContentIntent(openIntent()).setAutoCancel(true).addAction(android.R.drawable.ic_media_play,"Resume all",resume).build())}
 }
 private fun baseNotice(text:String,progress:Int,indeterminate:Boolean,cancelId:String?=null):Notification{
  val pause=PendingIntent.getService(this,992,Intent(this,DownloadService::class.java).setAction("pause"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val builder=NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
   .setContentTitle("QTools Download Manager").setContentText(text)
   .setContentIntent(openIntent()).setOnlyAlertOnce(true).setOngoing(true).setProgress(100,progress,indeterminate)
   .addAction(android.R.drawable.ic_media_pause,"Pause all",pause)
  if(cancelId!=null){val cancel=PendingIntent.getService(this,cancelId.hashCode(),Intent(this,DownloadService::class.java).setAction("cancel").setData(android.net.Uri.parse("qtools://download/"+cancelId)).putExtra("id",cancelId),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE);builder.addAction(android.R.drawable.ic_menu_close_clear_cancel,"Cancel download",cancel)}
  return builder.build()
 }
 private fun notice():Notification{
  val rows=JSONArray(engine.snapshot());var done=0L;var total=0L;var count=0;var known=true;var cancelId:String?=null
  for(i in 0 until rows.length()){
   val j=rows.getJSONObject(i)
   if(j.optString("state") in listOf("queued","waiting","connecting","downloading","verifying","publishing","pausing")){
    count++;if(j.optString("state")!="publishing")cancelId=j.getString("id");done+=j.optLong("done");val size=j.optLong("size",-1);if(size<0)known=false else total+=size
   }
  }
  return baseNotice(if(count==0)"Preparing downloads" else "$count download(s) in progress",if(total>0)(done.toDouble()/total*100).toInt().coerceIn(0,100) else 0,!known||total<=0,if(count==1)cancelId else null)
 }
 override fun onTimeout(startId:Int,fgsType:Int){
  handler.post{runCatching{engine.stopActive()};runCatching{DownloadWake.notifyReady(this)};runCatching{pausedNotice()}}
  stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
 }
 override fun onDestroy(){
  active=false;destroyed=true
  handler.removeCallbacks(poll);handler.post{if(!active)runCatching{engine.stopActive()};thread.quitSafely()}
  super.onDestroy()
 }
 override fun onBind(intent:Intent?):IBinder?=null
}
