package com.qtools.originos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** User-enabled continuous tracking; no restart from boot or hidden alarms. */
class BatteryMonitorService:Service(){
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop"){stopSelf();return START_NOT_STICKY}
        try{
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("qtools_battery_tracking","Battery tracking",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,7120,Intent(this,BatteryMonitorService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val open=packageManager.getLaunchIntentForPackage(packageName)?.let{PendingIntent.getActivity(this,7120,it,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)}
            val notification=Notification.Builder(this,"qtools_battery_tracking").setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("QTools battery tracking").setContentText("Recording battery and screen activity").setOngoing(true)
                .setContentIntent(open).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
            if(Build.VERSION.SDK_INT>=34)startForeground(7120,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)else startForeground(7120,notification)
            BatteryEngine.get(this).setService(true)
        }catch(_:Exception){stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){BatteryEngine.get(this).setService(false);super.onDestroy()}
}
