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
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray

class DownloadService:Service(){
 companion object {
  private const val CHANNEL="qtools_downloads"
  private const val NOTICE=41871
  @Volatile var active=false
   private set
  fun start(context:Context){ContextCompat.startForegroundService(context,Intent(context,DownloadService::class.java))}
 }
 private val handler=Handler(Looper.getMainLooper())
 private val engine by lazy{DownloadEngine.get(this)}
 private val manager by lazy{getSystemService(NotificationManager::class.java)}
 private val lastStates=mutableMapOf<String,String>()
 private val poll=object:Runnable{
  override fun run(){
   val active=engine.tick();reportTerminal()
   if(!active)DownloadWake.schedule(this@DownloadService)
   if(!active){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return}
   runCatching{manager.notify(NOTICE,notice())};handler.postDelayed(this,1000)
  }
 }
 override fun onCreate(){super.onCreate();active=true;if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(NotificationChannel(CHANNEL,"Downloads",NotificationManager.IMPORTANCE_LOW));reportTerminal(false)}
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  startForeground(NOTICE,notice())
  when(intent?.action){"pause"->engine.all("pause");"resume"->engine.all("resume");else->if(intent!=null)engine.promoteManual()}
  DownloadWake.schedule(this)
  handler.removeCallbacks(poll);handler.post(poll)
  return START_STICKY
 }
 private fun reportTerminal(notify:Boolean=true){
  val rows=JSONArray(engine.snapshot())
  for(i in 0 until rows.length()){
   val row=rows.getJSONObject(i);val id=row.getString("id");val state=row.getString("state")
   val prior=lastStates.put(id,state)
   if(notify&&engine.notificationsEnabled()&&prior!=null&&prior!=state&&state in listOf("completed","failed")){
    val open=PendingIntent.getActivity(this,991,Intent(this,MainActivity::class.java).putExtra("qtools.openDownloads",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    manager.notify(id.hashCode(),NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
      .setContentTitle(if(state=="completed")"Download complete" else "Download failed")
      .setContentText(row.optString("name").ifBlank{"Download"}).setContentIntent(open).setAutoCancel(true).build())
   }
  }
 }
 private fun notice():Notification{
  val rows=JSONArray(engine.snapshot());var done=0L;var total=0L;var count=0;var known=true
  for(i in 0 until rows.length()){
   val j=rows.getJSONObject(i)
   if(j.optString("state") in listOf("queued","waiting","connecting","downloading","verifying","publishing","pausing")){
    count++;done+=j.optLong("done");val size=j.optLong("size",-1);if(size<0)known=false else total+=size
   }
  }
  val open=PendingIntent.getActivity(this,991,Intent(this,MainActivity::class.java).putExtra("qtools.openDownloads",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val pause=PendingIntent.getService(this,992,Intent(this,DownloadService::class.java).setAction("pause"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  return NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
   .setContentTitle("QTools Download Manager").setContentText(if(count==0)"Preparing downloads" else "$count download(s) in progress")
   .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
   .setProgress(100,if(total>0)(done.toDouble()/total*100).toInt().coerceIn(0,100) else 0,!known||total<=0)
   .addAction(android.R.drawable.ic_media_pause,"Pause all",pause).build()
 }
 override fun onTimeout(startId:Int,fgsType:Int){engine.stopActive();DownloadWake.notifyReady(this);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
 override fun onDestroy(){active=false;handler.removeCallbacks(poll);engine.stopActive();super.onDestroy()}
 override fun onBind(intent:Intent?):IBinder?=null
}
