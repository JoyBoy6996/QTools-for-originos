package com.qtools.originos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import io.github.muntashirakon.adb.PairingConnectionCtx
import io.github.muntashirakon.adb.android.AdbMdns
import java.util.UUID
import java.util.concurrent.Executors
import org.json.JSONObject

/** Temporary user-started foreground service. Settings and mDNS events, no idle timer/polling. */
class WirelessAdbPairingService:Service(){
    companion object{
        const val BEGIN="qtools.wireless.BEGIN"
        private const val REPLY="qtools.wireless.REPLY"
        private const val CANCEL="qtools.wireless.CANCEL"
        private const val CODE="qtools.wireless.CODE"
        private const val CHANNEL="qtools_wireless_pairing"
        private const val NOTIFICATION=8701
        private const val RESULT=8702
        @Volatile internal var running=false
            private set
        @Volatile private var phase="idle"
        @Volatile private var message=""
        @Volatile private var port=0
        internal fun notifications(c:Context):Boolean{
            val manager=c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            return manager.areNotificationsEnabled()&&
                (Build.VERSION.SDK_INT<26||manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE)
        }
        internal fun markStarting(){if(!running){phase="starting";message="Preparing pairing…";port=0}}
        internal fun markStartFailed(){if(!running){phase="error";message="Pairing setup could not start."}}
        internal fun markCancelled(){if(!running){phase="cancelled";message="Pairing cancelled.";port=0}}
        private fun wifi(c:Context):Any=try{
            val manager=c.getSystemService(android.net.ConnectivityManager::class.java)
            if(manager==null)JSONObject.NULL else manager.allNetworks.any{network->
                manager.getNetworkCapabilities(network)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)==true
            }
        }catch(_:Exception){JSONObject.NULL}
        internal fun status(c:Context)=JSONObject().put("supported",WirelessAdbTransport.supported())
            .put("developer",WirelessAdbTransport.developer(c)).put("debugging",WirelessAdbTransport.debugging(c))
            .put("developerPage",WirelessAdbSettings.developerPage(c)).put("wifi",wifi(c))
            .put("saved",WirelessAdbCredentials.saved(c)).put("running",running).put("phase",phase)
            .put("message",message).put("notifications",notifications(c))
        internal fun settingsIntent(c:Context,step:Int):Intent=WirelessAdbSettings.notificationIntent(c,step)
    }
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var manager:NotificationManager
    private var discovery:AdbMdns?=null
    private var discoveryEpoch=0
    private var discoveryRetries=0
    private val retryDiscovery=Runnable{
        if(running&&phase=="discovering"&&port==0){
            if(discoveryRetries<3){discoveryRetries++;stopDiscovery();updateSteps()}
            else{
                message="Pairing service not found. Reopen the pairing code dialog or retry Pair device."
                publish()
                Toast.makeText(this,message,Toast.LENGTH_LONG).show()
            }
        }
    }
    private var observerRegistered=false
    private var session=""
    @Volatile private var generation=0
    @Volatile private var exchange:PairingConnectionCtx?=null
    private val credentialCommit=Any()
    private val timeout=Runnable{finish("timeout","Pairing timed out. Tap Pair device to try again.")}
    private val observer=object:ContentObserver(main){override fun onChange(selfChange:Boolean){updateSteps()}}
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate(){
        super.onCreate()
        manager=getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Wireless ADB pairing",NotificationManager.IMPORTANCE_HIGH)
            .apply{description="Temporary instructions and secure pairing-code reply";setShowBadge(false);lockscreenVisibility=Notification.VISIBILITY_SECRET})
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent==null){if(!running)stopSelf(startId);return START_NOT_STICKY}
        when(intent.action){
            BEGIN->if(!running){
                session=UUID.randomUUID().toString();generation++;running=true;port=0;discoveryRetries=0;phase="setup";message=""
                try{
                    if(Build.VERSION.SDK_INT>=34)startForeground(NOTIFICATION,notification(),android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                    else startForeground(NOTIFICATION,notification())
                    check(WirelessAdbTransport.supported()){"Wireless ADB requires Android 11+ and the owner profile"}
                    check(notifications(this)){"Allow QTools pairing notifications first"}
                    contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),false,observer)
                    observerRegistered=true
                    contentResolver.registerContentObserver(Settings.Global.getUriFor("adb_wifi_enabled"),false,observer)
                    main.postDelayed(timeout,WirelessAdbPolicy.PAIR_TIMEOUT_MS)
                    updateSteps()
                }catch(_:Exception){finish("error","Pairing setup could not start. Check notification permission and retry.")}
            }
            REPLY->if(running&&intent.data?.lastPathSegment==session){
                val code=RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE)?.toString().orEmpty()
                submit(code)
            }else if(!running)stopSelf(startId)
            CANCEL->if(running&&intent.data?.lastPathSegment==session)finish("cancelled","Pairing cancelled.") else if(!running)stopSelf(startId)
            else->if(!running)stopSelf(startId)
        }
        return START_NOT_STICKY
    }
    private fun updateSteps(){
        if(!running||phase=="pairing")return
        try{
            if(!WirelessAdbTransport.developer(this)){
                stopDiscovery();discoveryRetries=0;port=0;phase="developer";message="Enable Developer Options. If unavailable, tap Build number or Software version seven times in About phone.";publish();return
            }
            if(!WirelessAdbTransport.debugging(this)){
                stopDiscovery();discoveryRetries=0;port=0;phase="debugging";message="Enable Wireless Debugging in Developer Options.";publish();return
            }
            if(discovery!=null){publish();return}
            phase="discovering";message="Open Wireless Debugging and tap Pair device with pairing code.";port=0
            val epoch=++discoveryEpoch
            val d=AdbMdns(this,AdbMdns.SERVICE_TYPE_TLS_PAIRING){address,p->main.post{
                if(!running||discoveryEpoch!=epoch||phase=="pairing"||!WirelessAdbTransport.developer(this)||!WirelessAdbTransport.debugging(this))return@post
                if(WirelessAdbTransport.local(address)&&WirelessAdbPolicy.validPort(p)){
                    main.removeCallbacks(retryDiscovery)
                    if(port!=p||phase!="code"){port=p;phase="code";message="Enter the six-digit pairing code shown by Android.";publish()}
                }else if(p<0){port=0;phase="discovering";message="Open Android's pairing code dialog again.";publish();scheduleRetry()}
            }}
            discovery=d;d.start();publish();scheduleRetry()
        }catch(_:Exception){stopDiscovery();port=0;phase="discovering";message="Discovery unavailable. Reopen the pairing code dialog to retry.";publish();scheduleRetry()}
    }
    private fun scheduleRetry(){
        main.removeCallbacks(retryDiscovery)
        if(running&&phase=="discovering")main.postDelayed(retryDiscovery,8000)
    }
    private fun stopDiscovery(){discoveryEpoch++;main.removeCallbacks(retryDiscovery);val d=discovery;discovery=null;try{d?.stop()}catch(_:Exception){}}
    private fun submit(raw:String){
        if(phase!="code"||!WirelessAdbPolicy.validPort(port))return
        if(!WirelessAdbTransport.developer(this)||!WirelessAdbTransport.debugging(this)){updateSteps();return}
        val pair=try{WirelessAdbPolicy.reply(raw,port)}catch(_:Exception){message="Enter only the six-digit pairing code.";publish();return}
        val epoch=++generation
        phase="pairing";message="Authenticating with Android…";stopDiscovery();publish()
        worker.execute{
            var success=false
            try{
                WirelessAdbTransport.exclusive(this){
                    check(running&&generation==epoch)
                    val identity=WirelessAdbCredentials.load(this)?:WirelessAdbCredentials.generate()
                    val code=pair.second.toByteArray(Charsets.US_ASCII)
                    try{
                        val client=PairingConnectionCtx(WirelessAdbPolicy.LOOPBACK,pair.first,code,identity.privateKey,identity.certificate,"QTools")
                        exchange=client
                        try{
                            check(running&&generation==epoch)
                            client.start()
                            synchronized(credentialCommit){
                                check(running&&generation==epoch)
                                WirelessAdbCredentials.save(this,identity)
                                success=true
                            }
                        }finally{try{client.close()}finally{exchange=null}}
                    }finally{code.fill(0)}
                }
            }catch(_:Exception){}
            main.post{
                if(!running||generation!=epoch)return@post
                if(success)finish("paired","Successfully paired. Return to QTools and tap Start Domain.")
                else{phase="retry";port=0;discoveryRetries=0;updateSteps();message="Pairing failed. Reopen the pairing code dialog and try the new code.";publish();Toast.makeText(this,"Pairing failed. Please try again.",Toast.LENGTH_LONG).show()}
            }
        }
    }
    private fun intentFor(action:String,request:Int,mutable:Boolean=false):PendingIntent{
        val i=Intent(this,WirelessAdbPairingService::class.java).setAction(action).setData(android.net.Uri.parse("qtools://wireless-pairing/"+session))
        val flag=if(mutable&&Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else if(mutable)0 else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this,request,i,PendingIntent.FLAG_UPDATE_CURRENT or flag)
    }
    private fun notification():Notification{
        val step=if(phase=="developer")1 else 2
        val settings=PendingIntent.getActivity(this,11,settingsIntent(this,step),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title=when(phase){"developer"->"Step 1 · Developer Options";"debugging"->"Step 2 · Wireless Debugging";"code"->"Pairing service found";"pairing"->"Pairing QTools";else->"Wireless ADB setup"}
        val b=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(message.ifBlank{"Preparing pairing…"}).setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(settings).setVisibility(Notification.VISIBILITY_SECRET).setOngoing(true).setOnlyAlertOnce(phase!="code")
        if(phase=="code"&&WirelessAdbPolicy.validPort(port)){
            val remote=RemoteInput.Builder(CODE).setLabel("Six-digit pairing code").build()
            b.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_send,"Enter pairing code",intentFor(REPLY,12,true))
                .addRemoteInput(remote).setAllowGeneratedReplies(false).build())
        }
        b.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_manage,"Open settings",settings).build())
        b.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Cancel",intentFor(CANCEL,13)).build())
        return b.build()
    }
    private fun publish(){
        if(running)try{manager.notify(NOTIFICATION,notification())}catch(_:Exception){finish("error","Pairing notification unavailable.")}
    }
    private fun finish(next:String,text:String){
        if(!running)return
        synchronized(credentialCommit){running=false;generation++}
        exchange?.abort();stopDiscovery();main.removeCallbacks(timeout)
        if(observerRegistered){try{contentResolver.unregisterContentObserver(observer)}catch(_:Exception){};observerRegistered=false}
        port=0;phase=next;message=text
        stopForeground(STOP_FOREGROUND_REMOVE)
        if(next=="paired")try{
            manager.notify(RESULT,Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.checkbox_on_background)
                .setContentTitle("QTools · Successfully paired").setContentText("Return to Access and start Domain.").setVisibility(Notification.VISIBILITY_SECRET)
                .setAutoCancel(true).setTimeoutAfter(10000).build())
        }catch(_:Exception){}
        stopSelf()
    }
    override fun onTaskRemoved(rootIntent:Intent?){finish("cancelled","Pairing cancelled.");super.onTaskRemoved(rootIntent)}
    override fun onDestroy(){
        if(running)finish("cancelled","Pairing stopped.")
        main.removeCallbacksAndMessages(null);exchange?.abort();worker.shutdownNow();stopDiscovery();super.onDestroy()
    }
}
