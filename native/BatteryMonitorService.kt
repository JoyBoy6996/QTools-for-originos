package com.qtools.originos

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Only the explicitly requested tracking service. No overlay or second event loop. */
class BatteryMonitorService:Service(){
    private val handler=Handler(Looper.getMainLooper())
    private val engine by lazy{BatteryEngine.get(this)}
    private val prefs by lazy{getSharedPreferences("qtools_battery",MODE_PRIVATE)}
    private var attached=false
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop"){
            engine.stopServiceTracking{handler.post{stopSelfResult(startId)}}
            return START_NOT_STICKY
        }
        if(BatteryMath.monitoringMode(prefs.getString("mode","off"))=="off"){
            stopSelfResult(startId);return START_NOT_STICKY
        }
        try{
            if(!attached){
                val notice=BatteryNotice.build(this,null,true)
                if(Build.VERSION.SDK_INT>=34)startForeground(BatteryNotice.FOREGROUND,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                else startForeground(BatteryNotice.FOREGROUND,notice)
                attached=true
            }
            engine.setService(true)
            return START_STICKY
        }catch(_:Exception){stopSelfResult(startId);return START_NOT_STICKY}
    }
    override fun onDestroy(){
        if(attached){attached=false;engine.setService(false)}
        super.onDestroy()
    }
}
