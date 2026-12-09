package com.qtools.originos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale

/** Explicit foreground tracking/widget. The widget stops sampling on screen-off. */
class BatteryMonitorService:Service(){
    private val handler=Handler(Looper.getMainLooper())
    private val engine by lazy{BatteryEngine.get(this)}
    private val prefs by lazy{getSharedPreferences("qtools_battery",MODE_PRIVATE)}
    private val wm by lazy{getSystemService(WINDOW_SERVICE) as WindowManager}
    private var view:TextView?=null
    private var params:WindowManager.LayoutParams?=null
    private var destroyed=false
    private var reading=false
    private var receiverRegistered=false
    private val tick=Runnable{render()}
    private val screens=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){render()}
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate(){
        super.onCreate()
        val filter=IntentFilter().apply{addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_USER_PRESENT)}
        @Suppress("DEPRECATION")
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screens,filter,Context.RECEIVER_NOT_EXPORTED)else registerReceiver(screens,filter)
        receiverRegistered=true
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop"){engine.stopServiceTracking();stopSelf();return START_NOT_STICKY}
        try{
            val manager=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel("qtools_battery_tracking","Battery tracking",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,7120,Intent(this,BatteryMonitorService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val open=packageManager.getLaunchIntentForPackage(packageName)?.let{PendingIntent.getActivity(this,7120,it,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)}
            val notification=Notification.Builder(this,"qtools_battery_tracking").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("QTools battery monitor").setContentText("Battery tracking or floating widget enabled").setOngoing(true)
                .setContentIntent(open).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
            if(Build.VERSION.SDK_INT>=34)startForeground(7120,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)else startForeground(7120,notification)
            engine.setService(true);render()
        }catch(_:Exception){stopSelf()}
        return START_NOT_STICKY
    }
    private fun allowed()=!destroyed&&Build.VERSION.SDK_INT>=26&&prefs.getBoolean("overlay",false)&&Settings.canDrawOverlays(this)&&
        (getSystemService(POWER_SERVICE) as PowerManager).isInteractive&&!(getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
    private fun remove(){
        handler.removeCallbacks(tick)
        view?.let{try{wm.removeView(it)}catch(_:Exception){}}
        view=null;params=null
    }
    private fun attach():TextView{
        view?.let{return it}
        val density=resources.displayMetrics.density
        fun dp(n:Int)=(n*density).toInt()
        val tv=TextView(this).apply{
            setTextColor(Color.WHITE);textSize=12f;typeface=Typeface.MONOSPACE
            setPadding(dp(12),dp(8),dp(12),dp(8))
            background=GradientDrawable().apply{setColor(0xe619191b.toInt());cornerRadius=dp(8).toFloat()}
            contentDescription="QTools battery readings"
        }
        val lp=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT).apply{
            gravity=Gravity.TOP or Gravity.LEFT;x=dp(12);y=dp(160)
        }
        var startX=0f;var startY=0f;var left=0;var top=0
        tv.setOnTouchListener{_,ev->
            when(ev.actionMasked){
                MotionEvent.ACTION_DOWN->{startX=ev.rawX;startY=ev.rawY;left=lp.x;top=lp.y;true}
                MotionEvent.ACTION_MOVE->{
                    val display=resources.displayMetrics
                    lp.x=(left+ev.rawX-startX).toInt().coerceIn(0,(display.widthPixels-tv.width).coerceAtLeast(0))
                    lp.y=(top+ev.rawY-startY).toInt().coerceIn(0,(display.heightPixels-tv.height).coerceAtLeast(0))
                    try{wm.updateViewLayout(tv,lp)}catch(_:Exception){};true
                }
                MotionEvent.ACTION_UP->{tv.performClick();true}
                else->true
            }
        }
        wm.addView(tv,lp);view=tv;params=lp;return tv
    }
    private fun render(){
        handler.removeCallbacks(tick)
        if(!allowed()){remove();return}
        if(reading){handler.postDelayed(tick,1000);return}
        reading=true
        if(!engine.post{
            val j=try{BatteryReadings.read(this,200)}catch(_:Exception){null}
            handler.post{
                reading=false
                if(!allowed()){remove();return@post}
                try{
                    fun fmt(key:String,unit:String,d:Int):String{
                        val v=j?.optDouble(key,Double.NaN)?:Double.NaN
                        return if(v.isFinite())String.format(Locale.US,"%."+d+"f",v)+unit else "—"
                    }
                    attach().text=fmt("batteryPercent","%",0)+" · "+fmt("batteryPowerW"," W",2)+" · "+fmt("batteryC"," °C",1)
                    handler.postDelayed(tick,1000)
                }catch(_:Exception){remove()}
            }
        })reading=false
    }
    override fun onDestroy(){
        destroyed=true;remove()
        if(receiverRegistered)try{unregisterReceiver(screens)}catch(_:Exception){}
        engine.setService(false);super.onDestroy()
    }
}
