package com.qtools.originos

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.concurrent.Executors

/** Inexact scheduling. Modern Android may require a user tap to start the dataSync foreground service. */
internal object DownloadWake {
 private const val CHANNEL="qtools_download_schedule"
 private const val ID=41872
 private fun alarm(context:Context)=PendingIntent.getBroadcast(context,ID,Intent(context,DownloadWakeReceiver::class.java).setAction("qtools.download.DUE"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
 fun schedule(context:Context){
  val engine=DownloadEngine.get(context)
  val time=engine.nextWake()
  val manager=context.getSystemService(AlarmManager::class.java)
  val intent=alarm(context)
  manager.cancel(intent)
  if(time>0)manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,maxOf(time,System.currentTimeMillis()+1000),intent)
 }
 fun notifyReady(context:Context){
  val engine=DownloadEngine.get(context)
  if(!engine.hasReady()||!engine.notificationsEnabled())return
  val manager=context.getSystemService(NotificationManager::class.java)
  if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(NotificationChannel(CHANNEL,"Scheduled downloads",NotificationManager.IMPORTANCE_DEFAULT))
  val open=PendingIntent.getActivity(context,ID,Intent(context,MainActivity::class.java).putExtra("qtools.openDownloads",true).putExtra("qtools.resumeDownloads",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  runCatching{manager.notify(ID,NotificationCompat.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
   .setContentTitle("QTools downloads ready").setContentText("Tap to continue queued or scheduled downloads")
   .setContentIntent(open).setAutoCancel(true).build())}
 }
 fun launchIfAllowed(context:Context,boot:Boolean){
  val engine=DownloadEngine.get(context)
  engine.markDue();schedule(context)
  if(!engine.hasReady()||DownloadService.active)return
  // BOOT_COMPLETED cannot start dataSync on current Android. Inexact alarms are not FGS exemptions.
  if(Build.VERSION.SDK_INT>=31){notifyReady(context);return}
  try{DownloadService.start(context)}catch(e:Exception){notifyReady(context)}
 }
}
class DownloadWakeReceiver:BroadcastReceiver(){
 companion object{private val worker=Executors.newSingleThreadExecutor()}
 override fun onReceive(context:Context,intent:Intent){
  val result=goAsync()
  worker.execute{try{DownloadWake.launchIfAllowed(context.applicationContext,intent.action==Intent.ACTION_BOOT_COMPLETED)}finally{result.finish()}}
 }
}
