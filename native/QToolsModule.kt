package com.qtools.originos

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import android.provider.Settings
import android.net.Uri
import android.content.pm.ApplicationInfo
import android.os.Build
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Bundle
import android.os.Looper
import android.app.Activity
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.LifecycleEventListener
import com.facebook.react.modules.core.DeviceEventManagerModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.ReadableArray
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import rikka.shizuku.Shizuku

class QToolsModule(private val react: ReactApplicationContext) : ReactContextBaseJavaModule(react) {
    private val runtime = QToolsRuntime.get(react)
    private fun lane(threads:Int,queue:Int)=java.util.concurrent.ThreadPoolExecutor(threads,threads,15,TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue<Runnable>(queue)).apply{allowCoreThreadTimeOut(true)}
    private val controlWorker=lane(1,8)
    private val readWorker=lane(2,8)
    private val verificationWorker=lane(1,4)
    @Volatile private var uiAvailable=false
    private val uiProof=QpeUiProof{uiAvailable&&react.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED&&currentActivity!=null}
    private val readOps=setOf("monitorSnapshot","hardwareDetails","deviceDiagnostics","selectedProviderStatus",
        "monitorConnectionStatus","daemonStatus","getUiPreferences","getQualityPreferences","backgroundStatus",
        "listHistory","historyDetail","getIncludedGames","listLaunchableApps","overlaySettings")
    private fun rpc(method:String,p:Promise,args:Bundle=Bundle()){
        if(!uiAvailable){p.reject("CLOSED","QTools UI closed");return}
        if(method in setOf("startDaemon","forceStopDaemons","startWirelessDaemon","recoverWirelessDaemon","prepareCommandActivation","disableDebugging"))args.putBinder("ui",uiProof)
        val worker=if(method in readOps)readWorker else controlWorker
        try{worker.execute{
            try{
                val result=QpeMonitorRpc.client(react,method,args)
                if(method=="prepareCommandActivation"){
                    val command=result as? String?:error("Command unavailable")
                    react.runOnUiQueueThread{
                        try{
                            check(uiAvailable&&react.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED&&currentActivity!=null){"Open QTools to copy the command"}
                            val clipboard=react.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val clip=android.content.ClipData.newPlainText("QTools activation command",command)
                            clip.description.extras=android.os.PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
                            clipboard.setPrimaryClip(clip)
                            p.resolve(command)
                        }catch(e:Exception){p.reject("COMMAND_COPY",e)}
                    }
                }else p.resolve(result)
            }catch(e:Exception){p.reject("QPE_ENGINE",e)}
        }}catch(e:Exception){p.reject("BUSY",e)}
    }
    private fun extraArgs(a:ReadableArray)=Bundle().apply{
        putStringArrayList("packages",ArrayList((0 until a.size()).mapNotNull{a.getString(it)}))
    }
    override fun getName() = "QTools"
    override fun initialize(){super.initialize();uiAvailable=true;runtime.attach(react)}
    override fun invalidate(){react.runOnUiQueueThread{exitGraphFullscreen()};uiAvailable=false;controlWorker.shutdownNow();readWorker.shutdownNow();verificationWorker.shutdownNow();runtime.detach(react);super.invalidate()}
    private var graphActivity:android.app.Activity?=null
    private var graphOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var graphStatusVisible=true
    private var graphNavVisible=true
    private var graphBarsBehavior=0
    private fun exitGraphFullscreen(){
        val activity=graphActivity?:return
        graphActivity=null
        val controller=androidx.core.view.WindowCompat.getInsetsController(activity.window,activity.window.decorView)
        controller.systemBarsBehavior=graphBarsBehavior
        if(graphStatusVisible)controller.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        else controller.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        if(graphNavVisible)controller.show(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        else controller.hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        activity.requestedOrientation=graphOrientation
    }
    @ReactMethod fun setGraphFullscreen(enabled:Boolean){
        react.runOnUiQueueThread{
            if(!enabled){exitGraphFullscreen();return@runOnUiQueueThread}
            val activity=currentActivity?:return@runOnUiQueueThread
            if(graphActivity===activity)return@runOnUiQueueThread
            exitGraphFullscreen()
            graphActivity=activity
            graphOrientation=activity.requestedOrientation
            val root=androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
            graphStatusVisible=root?.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars())?:true
            graphNavVisible=root?.isVisible(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?:true
            activity.requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val controller=androidx.core.view.WindowCompat.getInsetsController(activity.window,activity.window.decorView)
            graphBarsBehavior=controller.systemBarsBehavior
            controller.systemBarsBehavior=androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }
    @ReactMethod fun setScreenAwake(enabled:Boolean) { runtime.setScreenAwake(enabled) }
    @ReactMethod fun consumeCompletedSession(promise:Promise) { runtime.consumeCompletedSession(QpeResult.react(promise)) }
    @ReactMethod fun getReportFolder(promise:Promise) { runtime.getReportFolder(QpeResult.react(promise)) }
    @ReactMethod fun chooseReportFolder(promise:Promise) { runtime.chooseReportFolder(QpeResult.react(promise)) }
    @ReactMethod fun saveReportToDevice(id:String,format:String,promise:Promise) { runtime.saveReportToDevice(id, format, QpeResult.react(promise)) }
    @ReactMethod fun saveVisualReportToDevice(id:String,format:String,presentation:String,promise:Promise) { runtime.saveReportToDevice(id,format,QpeResult.react(promise),presentation) }
    @ReactMethod fun openSavedReport(uri:String,format:String,promise:Promise) { runtime.openSavedReport(uri, format, QpeResult.react(promise)) }
    @ReactMethod fun getQualityPreferences(promise:Promise) { rpc("getQualityPreferences",promise) }
    @ReactMethod fun saveQualityPreferences(raw:String,promise:Promise) { rpc("saveQualityPreferences",promise,Bundle().apply{putString("raw",raw)}) }
    @ReactMethod fun renameSession(id:String,name:String,promise:Promise) { rpc("renameSession",promise,Bundle().apply{putString("id",id);putString("name",name)}) }
    @ReactMethod fun getUiPreferences(promise: Promise) { rpc("getUiPreferences",promise) }
    @ReactMethod fun saveUiPreferences(raw: String, promise: Promise) { rpc("saveUiPreferences",promise,Bundle().apply{putString("raw",raw)}) }
    @ReactMethod fun uiHaptic() { runtime.uiHaptic() }
    @ReactMethod fun launchApp(packageName: String, promise: Promise) { runtime.launchApp(packageName, QpeResult.react(promise)) }
    // Independent local UI persistence; never enters the privileged monitor RPC lane.
    private fun communityVerification(promise:Promise,work:()->String){
        if(!uiAvailable){promise.reject("CLOSED","QTools UI closed");return}
        try{verificationWorker.execute{
            try{promise.resolve(work())}catch(e:Exception){promise.reject("COMMUNITY_VERIFICATION",e)}
        }}catch(e:Exception){promise.reject("BUSY",e)}
    }
    @ReactMethod fun communityVerificationStatus(promise:Promise)=communityVerification(promise){CommunityVerification.status(react)}
    @ReactMethod fun communityVerificationOpened(install:String,step:String,promise:Promise)=communityVerification(promise){CommunityVerification.opened(react,install,step)}
    @ReactMethod fun communityVerificationComplete(install:String,promise:Promise)=communityVerification(promise){CommunityVerification.complete(react,install)}
    @ReactMethod fun appVersion(promise: Promise) { runtime.appVersion(QpeResult.react(promise)) }
    @ReactMethod fun consumeUpgradeNotice(promise:Promise) { rpc("consumeUpgradeNotice",promise) }
    @ReactMethod fun hardwareDetails(group: String, promise: Promise) { rpc("hardwareDetails",promise,Bundle().apply{putString("group",group)}) }
    @ReactMethod fun deviceDiagnostics(promise: Promise) { rpc("deviceDiagnostics",promise) }
    @ReactMethod fun resourceDiagnostics(promise:Promise){runtime.resourceDiagnostics(QpeResult.react(promise))}
    @ReactMethod fun overlaySettings(promise: Promise) { rpc("overlaySettings",promise) }
    @ReactMethod fun saveOverlaySettings(raw: String, promise: Promise) { rpc("saveOverlaySettings",promise,Bundle().apply{putString("raw",raw)}) }
    @ReactMethod fun requestOverlayPermission(promise: Promise) { runtime.requestOverlayPermission(QpeResult.react(promise)) }
    @ReactMethod fun connectionStatus(promise: Promise) { runtime.connectionStatus(QpeResult.react(promise)) }
    @ReactMethod fun status(promise: Promise) { runtime.status(QpeResult.react(promise)) }
    @ReactMethod fun authorize(promise: Promise) { runtime.authorize(QpeResult.react(promise)) }
    @ReactMethod fun authorizeDomainActivation(promise: Promise) { runtime.authorizeDomainActivation(QpeResult.react(promise)) }
    @ReactMethod fun timeStats(packageName: String, promise: Promise) { rpc("timeStats",promise,Bundle().apply{putString("packageName",packageName)}) }
    @ReactMethod fun layers(promise: Promise) { rpc("layers",promise) }
    @ReactMethod fun captureFrameTimes(packageName: String, promise: Promise) { rpc("captureFrameTimes",promise,Bundle().apply{putString("packageName",packageName)}) }
    @ReactMethod fun listLaunchableApps(promise: Promise) { rpc("listLaunchableApps",promise) }
    @ReactMethod fun getIncludedGames(promise: Promise) { rpc("getIncludedGames",promise) }
    @ReactMethod fun saveIncludedGames(raw: String, promise: Promise) { rpc("saveIncludedGames",promise,Bundle().apply{putString("raw",raw)}) }
    @ReactMethod fun listHistory(offset: Int, promise: Promise) { rpc("listHistory",promise,Bundle().apply{putInt("offset",offset)}) }
    @ReactMethod fun historyDetail(id: String, promise: Promise) { rpc("historyDetail",promise,Bundle().apply{putString("id",id)}) }
    @ReactMethod fun exportSession(id:String,format:String,promise:Promise) { runtime.exportSession(id, format, QpeResult.react(promise)) }
    @ReactMethod fun exportVisualSession(id:String,format:String,presentation:String,promise:Promise) { runtime.exportSession(id,format,QpeResult.react(promise),presentation) }
    @ReactMethod fun saveSessionNote(id:String,note:String,promise:Promise) { rpc("saveSessionNote",promise,Bundle().apply{putString("id",id);putString("note",note)}) }
    @ReactMethod fun deleteHistory(id: String, promise: Promise) { rpc("deleteHistory",promise,Bundle().apply{putString("id",id)}) }
    @ReactMethod fun appIcon(packageName: String, promise: Promise) { runtime.appIcon(packageName, QpeResult.react(promise)) }
    @ReactMethod fun controlRecording(minutes: Int, promise: Promise) { rpc("controlRecording",promise,Bundle().apply{putInt("minutes",minutes)}) }
    @ReactMethod fun startSystemMonitoring(promise: Promise) { rpc("startSystemMonitoring",promise) }
    @ReactMethod fun startAutoMonitoring(extraPackages: ReadableArray, promise: Promise) { rpc("startAutoMonitoring",promise,extraArgs(extraPackages)) }
    @ReactMethod fun startOverlayMonitoring(extraPackages: ReadableArray, promise: Promise) { rpc("startOverlayMonitoring",promise,extraArgs(extraPackages)) }
    @ReactMethod fun startMonitoring(packageName: String, promise: Promise) { rpc("startMonitoring",promise,Bundle().apply{putString("packageName",packageName)}) }
    @ReactMethod fun monitorSnapshot(promise: Promise) { rpc("monitorSnapshot",promise) }
    @ReactMethod fun stopMonitoring(promise: Promise) { rpc("stopMonitoring",promise) }
    @ReactMethod fun selectedProviderStatus(promise:Promise) { rpc("selectedProviderStatus",promise) }
    @ReactMethod fun monitorConnectionStatus(promise:Promise) { rpc("monitorConnectionStatus",promise) }
    @ReactMethod fun daemonStatus(promise:Promise) { rpc("daemonStatus",promise) }
    @ReactMethod fun selectDaemon(enabled:Boolean,promise:Promise) { rpc("selectDaemon",promise,Bundle().apply{putBoolean("enabled",enabled)}) }
    @ReactMethod fun stopDaemon(promise:Promise) { rpc("stopDaemon",promise) }
    @ReactMethod fun rotateDaemonKey(promise:Promise) { rpc("rotateDaemonKey",promise) }
    @ReactMethod fun forceStopDaemons(consent:Boolean,promise:Promise) { rpc("forceStopDaemons",promise,Bundle().apply{putBoolean("consent",consent)}) }
    @ReactMethod fun startDaemon(promise:Promise) { rpc("startDaemon",promise) }
    @ReactMethod fun prepareCommandActivation(mode:String,promise:Promise){rpc("prepareCommandActivation",promise,Bundle().apply{putString("mode",mode)})}
    @ReactMethod fun cancelCommandActivation(promise:Promise){rpc("cancelCommandActivation",promise)}
    @ReactMethod fun startWirelessDaemon(promise:Promise){rpc("startWirelessDaemon",promise)}
    @ReactMethod fun disableDebugging(target:String,consent:Boolean,promise:Promise){rpc("disableDebugging",promise,Bundle().apply{putString("target",target);putBoolean("consent",consent)})}
    @ReactMethod fun recoverWirelessDaemon(consent:Boolean,promise:Promise){rpc("recoverWirelessDaemon",promise,Bundle().apply{putBoolean("consent",consent)})}
    @ReactMethod fun backgroundStatus(promise:Promise){rpc("backgroundStatus",promise)}
    @ReactMethod fun openBatterySettings(promise:Promise){runtime.openBatterySettings(QpeResult.react(promise))}
}

/** Native engine owns monitoring; the UI instance is limited to Activity-only operations. */
internal class QToolsRuntime private constructor(private val context: android.content.Context) {
    companion object {
        @Volatile private var instance: QToolsRuntime? = null
        @Synchronized fun get(c:android.content.Context):QToolsRuntime =
            instance ?: QToolsRuntime(c.applicationContext).also{instance=it}
    }
    @Volatile private var bridge:ReactApplicationContext?=null
    private val currentActivity:Activity? get()=bridge?.currentActivity
    private val closed:Boolean get()=!QpeProcess.isEngine(context)&&bridge==null
    private val recoveryPrefs by lazy{context.getSharedPreferences("qtools_monitor_recovery",android.content.Context.MODE_PRIVATE)}
    private var lastRecoveryWrite=0L
    private class ServiceRequest(val promise: QpeResult, val call: (IQToolsService) -> String)

    private val main = Handler(Looper.getMainLooper())
    private val worker = java.util.concurrent.ScheduledThreadPoolExecutor(1).apply{removeOnCancelPolicy=true}
    private val iconWorker = Executors.newSingleThreadExecutor()
    private val exportWorker=Executors.newSingleThreadExecutor()
    // These fields belong to the worker thread, not the React Native UI.
    private val checkpoint = SessionCheckpoint()
    private val historyStore by lazy{check(QpeProcess.isEngine(context));HistoryStore(context)}
    private var lastRecordingWrite = 0L
    private var lastHistoryWriteMs=0L
    private var lastRecordingId = ""
    private var savedFinalId = ""
    private var historyError: String? = null
    private var overlayToken = 0L
    private var appCpuStartMs = 0L
    private var appCpuEndMs: Long? = null
    private fun appCpuMs(): Long? = if (appCpuStartMs == 0L) null else
        ((appCpuEndMs ?: android.os.Process.getElapsedCpuTime()) - appCpuStartMs).coerceAtLeast(0)
    private var monitorRemote: IQToolsService? = null
    private var checkpointTask: ScheduledFuture<*>? = null
    private var service: IQToolsService? = null
    private var pending: ServiceRequest? = null
    private val activationAccess by lazy{ToolsAccess(context,DaemonActivationService::class.java,"daemon_activation_v2"){IDaemonActivationService.Stub.asInterface(it)}}
    private var lastDaemonLaunch=Long.MIN_VALUE
    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, QToolsService::class.java.name))
        .daemon(false)
        .processNameSuffix("qtools")
        .version(16)
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (closed && pending==null && OverlayRuntime.reading==null) return
            val remote = IQToolsService.Stub.asInterface(binder)
            service = remote
            val request = pending
            pending = null
            if (request != null) dispatch(remote, request)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            pending?.promise?.reject("DISCONNECTED", "Shizuku service disconnected")
            pending = null
        }
    }

    private var domainPermissionCancel:(()->Unit)?=null
    private var nextDomainPermissionCode=0x5200
    private var folderRequest:QpeResult?=null
    private var awakeRequested=false
    private val folderCode=0x5147
    private val activityEvents=object:BaseActivityEventListener(){
        override fun onActivityResult(activity:Activity,requestCode:Int,resultCode:Int,data:Intent?){
            if(requestCode!=folderCode)return
            val promise=folderRequest?:return
            folderRequest=null
            if(resultCode!=Activity.RESULT_OK){promise.resolve(null);return}
            try{
                val result=data?:error("No folder selected")
                val uri=result.data?:error("No folder selected")
                LocalReports.remember(context,uri,result.flags)
                promise.resolve(uri.toString())
            }catch(e:Exception){promise.reject("FOLDER",e)}
        }
        override fun onNewIntent(intent:Intent){
            if(intent.hasExtra(CompletionNotice.EXTRA)){
                // MainActivity also updates its intent so a cold or not-yet-ready navigator can consume it.
                main.post { try{bridge?.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java)?.emit("qtools.openSession",null)}catch(_:Exception){} }
            }
        }
    }
    private fun applyAwake(enabled:Boolean){
        currentActivity?.window?.let{window->
            if(enabled)window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    private val lifecycle=object:LifecycleEventListener{
        override fun onHostResume(){applyAwake(awakeRequested);runCatching{FrameEngineRuntime.ensure(context)}}
        override fun onHostPause(){applyAwake(false)}
        override fun onHostDestroy(){applyAwake(false);awakeRequested=false}
    }
    fun attach(react:ReactApplicationContext){
        main.post{
            if(bridge===react)return@post
            bridge?.let{detachNow(it)}
            bridge=react
            react.addActivityEventListener(activityEvents)
            react.addLifecycleEventListener(lifecycle)
        }
    }
    private fun detachNow(react:ReactApplicationContext){
        if(bridge!==react)return
        applyAwake(false);awakeRequested=false
        domainPermissionCancel?.invoke()
        folderRequest?.reject("CLOSED","QTools UI closed");folderRequest=null
        react.removeActivityEventListener(activityEvents)
        react.removeLifecycleEventListener(lifecycle)
        pending?.promise?.reject("CLOSED","QTools UI closed");pending=null
        bridge=null
        // Do not tear down an active session when React Native is destroyed.
        // The UI never owns or unbinds the engine's Shizuku FPS service.
    }
    fun detach(react:ReactApplicationContext){main.post{detachNow(react)}}
    fun backgroundStatus(promise:QpeResult){
        val pm=context.getSystemService(android.os.PowerManager::class.java)
        promise.resolve(JSONObject().put("unrestricted",pm?.isIgnoringBatteryOptimizations(context.packageName)==true)
            .put("active",OverlayRuntime.reading!=null).put("recovery","Matching live daemon session only").toString())
    }
    fun openBatterySettings(promise:QpeResult){main.post{
        try{
            val activity=currentActivity?:error("Open QTools first")
            try{activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}catch(_:android.content.ActivityNotFoundException){
                activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.packageName)))
            }
            promise.resolve(true)
        }catch(e:Exception){promise.reject("BATTERY_SETTINGS",e)}
    }}
    fun setScreenAwake(enabled:Boolean){main.post{awakeRequested=enabled;applyAwake(enabled&&bridge?.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED)}}
    fun consumeCompletedSession(promise:QpeResult){
        main.post {
            val intent=currentActivity?.intent
            val id=intent?.getStringExtra(CompletionNotice.EXTRA)
            intent?.removeExtra(CompletionNotice.EXTRA)
            promise.resolve(id?.takeIf{it.isNotBlank()})
        }
    }
    fun getReportFolder(promise:QpeResult){try{promise.resolve(LocalReports.tree(context)?.toString())}catch(e:Exception){promise.reject("FOLDER",e)}}
    fun chooseReportFolder(promise:QpeResult){
        main.post {
            if(folderRequest!=null){promise.reject("FOLDER","Folder picker already open");return@post}
            try{
                val activity=currentActivity?:error("Open QTools first")
                folderRequest=promise
                val intent=Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
                if(Build.VERSION.SDK_INT>=26)intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:QTools"))
                activity.startActivityForResult(intent,folderCode)
            }catch(e:Exception){folderRequest=null;promise.reject("FOLDER",e)}
        }
    }
    fun saveReportToDevice(id:String,format:String,promise:QpeResult,presentation:String?=null){
        try{worker.execute{
            try{
                val item=JSONObject(QpeMonitorRpc.client(context,"historyDetail",Bundle().apply{putString("id",id)}) as String)
                val tree=LocalReports.tree(context)?:error("Select the QTools folder again")
                exportWorker.execute{
                    var temp:java.io.File?=null
                    try{
                        val generated=ReportExport.write(context,item,format,presentation)
                        temp=generated
                        promise.resolve(LocalReports.save(context,tree,generated,item,format))
                    }catch(e:Exception){promise.reject("SAVE_REPORT",e)}
                    finally{temp?.delete()}
                }
            }catch(e:Exception){promise.reject("SAVE_REPORT",e)}
        }}catch(e:Exception){promise.reject("CLOSED",e)}
    }
    fun openSavedReport(uri:String,format:String,promise:QpeResult){
        main.post{
            try{
                val activity=currentActivity?:error("Open QTools first")
                activity.startActivity(LocalReports.openIntent(context,uri,format))
                promise.resolve("Opened")
            }catch(e:Exception){promise.reject("OPEN_REPORT",e)}
        }
    }
    fun getQualityPreferences(promise:QpeResult){promise.resolve(uiPrefs.getString("quality","{}")?:"{}")}
    fun saveQualityPreferences(raw:String,promise:QpeResult)=submitCheckpoint(promise){
        require(raw.length<=65536){"Preferences too large"}
        val input=JSONObject(raw)
        val format=input.optString("exportFormat","pdf")
        val destination=input.optString("exportDestination","save")
        require(format in setOf("pdf","png","csv","json")&&destination in setOf("save","share"))
        val mode=input.optString("efficiencyMode","balanced").takeIf{it in setOf("eco","balanced","precision")}?: "balanced"
        val clean=JSONObject().put("exportFormat",format).put("exportDestination",destination).put("efficiencyMode",mode)
            .put("rememberExport",input.optBoolean("rememberExport",true))
            .put("individualCpu",input.optBoolean("individualCpu",false))
            .put("keepAwake",input.optBoolean("keepAwake",false))
            .put("recordingNotifications",input.optBoolean("recordingNotifications",true))
            .put("hiddenSeries",input.optJSONObject("hiddenSeries")?:JSONObject())
        check(uiPrefs.edit().putString("quality",clean.toString()).commit()){"Could not save preferences"}
        clean.toString()
    }
    fun renameSession(id:String,name:String,promise:QpeResult)=submitCheckpoint(promise){
        historyStore.rename(id,name.trim().take(80))
        historyStore.detail(id)
    }


    // UI-only preferences: deliberately isolated from recording and overlay state.
    private val uiPrefs by lazy { context.getSharedPreferences("qtools_ui", android.content.Context.MODE_PRIVATE) }

    // UI-only Easter egg, once per installed version change. Fresh installs are silent.
    fun consumeUpgradeNotice(promise:QpeResult)=submitCheckpoint<Boolean>(promise){
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        val version=info.versionName.orEmpty()
        val previous=uiPrefs.getString("noticed_app_version",null)
        if(version.isEmpty()||previous==version)false else{
            val saved=uiPrefs.edit().putString("noticed_app_version",version).commit()
            saved&&(previous!=null||info.lastUpdateTime>info.firstInstallTime)
        }
    }

    fun getUiPreferences(promise: QpeResult) {
        promise.resolve(uiPrefs.getString("appearance", "{}") ?: "{}")
    }

    fun saveUiPreferences(raw: String, promise: QpeResult) = submitCheckpoint(promise) {
        val input = JSONObject(raw)
        val mode = input.optString("mode", "AMOLED")
        val accent = input.optString("accent", "Ice")
        require(mode in setOf("AMOLED","Dark","Light","System") && accent in setOf("Monochrome","Ice","Mint","Violet","Amber","Rose"))
        val allowed = setOf("Games","BatteryMonitor","RamMonitor","Shell","MonsterMode","NetworkLock","FileManager","AppManager","RefreshRate","GameMode","FrameEngine","ApkEditor","FPS","RamBoost")
        val shortcuts = linkedSetOf<String>()
        val supplied = input.optJSONArray("quickAccess")
        if (supplied == null) shortcuts.addAll(listOf("Games","BatteryMonitor","RamMonitor","Shell"))
        else for (i in 0 until minOf(supplied.length(), 64)) {
            val id = supplied.opt(i)
            if (id is String && id in allowed) shortcuts.add(id)
            if (shortcuts.size == 4) break
        }
        val clean = JSONObject().put("mode",mode).put("accent",accent).put("haptics",input.optBoolean("haptics",true)).put("quickAccess",JSONArray(shortcuts.toList())).toString()
        check(uiPrefs.edit().putString("appearance",clean).commit()) { "Unable to save appearance" }
        clean
    }

    fun uiHaptic() {
        main.post { currentActivity?.window?.decorView?.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
    }

    fun launchApp(packageName: String, promise: QpeResult) {
        main.post {
            try {
                val activity = currentActivity ?: error("Open QTools first")
                val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: error("App is no longer launchable")
                activity.startActivity(intent)
                promise.resolve("Opened")
            } catch(error: Exception) { promise.reject("LAUNCH",error) }
        }
    }

    fun appVersion(promise: QpeResult) {
        try { @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName,0)
            promise.resolve(info.versionName ?: "Unknown")
        } catch(error: Exception) { promise.reject("VERSION",error) }
    }


    private val metrics by lazy{DeviceMetrics(context)}
    private val hardware by lazy{HardwareAccess(context,DeviceMetrics(context))}
    private val metricsWorker = java.util.concurrent.ScheduledThreadPoolExecutor(1).apply{removeOnCancelPolicy=true}
    private val providerStatusWorker=Executors.newSingleThreadExecutor()
    private val providerStatusBusy=java.util.concurrent.atomic.AtomicBoolean(false)
    // Only the metrics worker touches this cache; Home reuses recent processor samples.
    private var processorSample:JSONObject?=null
    private var batterySample:JSONObject?=null
    private val recordingHardwareCache=mutableMapOf<String,JSONObject>()
    private fun readHardware(group:String):JSONObject=hardware.snapshot(group).also{if(group=="processor")processorSample=it else if(group=="battery")batterySample=it}
    // Overlay requests are coalesced onto the existing metrics worker; no extra timer or FPS IPC.
    private val overlayHardwareQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private var overlayHardwareToken = 0L
    private val overlayAttempts=mutableMapOf<String,Long>()
    private val overlayCache=mutableMapOf<String,JSONObject>()
    private fun requestOverlayHardware() {
        val demand=OverlayRuntime.hardwareDemand?:return
        if(!overlayHardwareQueued.compareAndSet(false,true))return
        try{metricsWorker.execute {
            try{
                if(OverlayRuntime.hardwareDemand!=demand)return@execute
                if(overlayHardwareToken!=demand.token){overlayHardwareToken=demand.token;overlayAttempts.clear();overlayCache.clear()}
                val now=SystemClock.elapsedRealtime()
                val recording=telemetry.currentId()!=null
                val due=demand.groups.filter{g->now-(overlayAttempts[g]?:-10000L)>=(PerformanceCadence.groups[g]?:2000L)}
                if(!recording&&due.isNotEmpty()){
                    due.forEach{overlayAttempts[it]=now}
                    // Public-only groups need no privileged shell transaction.
                    for(group in due.filter{it in setOf("battery","network","display")})try{
                        // Use the same counter baseline and cache for overlay, recording and network details.
                        // The dashboard's separate DeviceMetrics instance cannot disrupt this interval.
                        if(group=="network"){
                            overlayCache[group]=hardware.snapshot(group,recording=true)
                            continue
                        }
                        val values=metrics.snapshot(false,false,false,group)
                        val at=SystemClock.elapsedRealtime()
                        val times=JSONObject()
                        PerformanceSampleTimes.fillMissing(times,values,at)
                        overlayCache[group]=JSONObject().put("values",values).put("sampledAt",at).put("fieldSampledAt",times)
                    }catch(_:Exception){/* Keep the timestamped cache; a single group failure cannot block others. */}
                    val shell=due.filter{it=="processor"||it=="memory"}.filter{group->
                        val cached=if(group=="processor")processorSample else null
                        if(cached!=null&&now-cached.optLong("sampledAt",-10000L) in 0L until 1000L&&
                            listOf("cpuUsage","gpuUsage").all{k->now-(cached.optJSONObject("fieldSampledAt")?.optLong(k,-10000L)?:-10000L) in 0L..4000L}){overlayCache[group]=cached;false}else true
                    }
                    if(shell.isNotEmpty()&&telemetry.currentId()==null){
                        hardware.recordingSnapshots(shell).forEachIndexed{i,raw->if(raw!=null){overlayCache[shell[i]]=raw;if(shell[i]=="processor")processorSample=raw}}
                    }
                }
                val source=if(telemetry.currentId()!=null)recordingHardwareCache else overlayCache
                OverlayRuntime.publishHardware(demand,OverlayRuntime.HardwareValues(demand.token,source.filterKeys{it in demand.groups}.toMap()))
            }catch(_:Exception){OverlayRuntime.publishHardware(demand,OverlayRuntime.HardwareValues(demand.token,emptyMap()))}
            finally{overlayHardwareQueued.set(false)}
        }}catch(_:Exception){overlayHardwareQueued.set(false)}
    }

    private val telemetry by lazy{SessionTelemetry(recordingCadence=true)}
    private var telemetryTask: ScheduledFuture<*>? = null
    private val telemetryScheduleLock=Any()
    private var telemetryScheduleGeneration=0L
    private fun cancelTelemetrySchedule():Long=synchronized(telemetryScheduleLock){
        telemetryScheduleGeneration++
        telemetryTask?.cancel(false);telemetryTask=null
        telemetryScheduleGeneration
    }
    private fun scheduleTelemetry(generation:Long,id:String,delay:Long,task:Runnable){
        synchronized(telemetryScheduleLock){
            if(generation!=telemetryScheduleGeneration||telemetry.currentId()!=id)return
            telemetryTask=metricsWorker.schedule(task,delay.coerceAtLeast(0L),TimeUnit.MILLISECONDS)
        }
    }
    private var metadataPackage=""
    // Metadata is captured at recording start, not inferred from the current app at report time.
    private fun recordingMetadata(pkg: String): JSONObject {
        val out=JSONObject().put("packageName",pkg).put("appVersion",JSONObject.NULL).put("device",Build.MANUFACTURER+" "+Build.MODEL).put("android",Build.VERSION.RELEASE)
            .put("soc",if(Build.VERSION.SDK_INT>=31) Build.SOC_MODEL else Build.HARDWARE)
        try{@Suppress("DEPRECATION") val info=context.packageManager.getPackageInfo(context.packageName,0);out.put("qtoolsVersion",info.versionName?:JSONObject.NULL)}catch(_:Exception){}
        try {
            @Suppress("DEPRECATION") val info=context.packageManager.getPackageInfo(pkg,0)
            out.put("appVersion",info.versionName?:JSONObject.NULL)
        } catch(_:Exception){}
        return out
    }
    private fun updateTelemetry(record:JSONObject,terminal:Boolean) {
        val id=record.optString("id")
        if(record.has("startElapsedMs")&&!terminal&&telemetry.currentId()!=id){
            metadataPackage=record.optString("packageName")
            telemetry.begin(id,record.getLong("startElapsedMs"),recordingMetadata(metadataPackage))
            val generation=cancelTelemetrySchedule()
            val due=PerformanceCadence.groups
            val armedAt=SystemClock.elapsedRealtime()
            metricsWorker.execute{recordingHardwareCache.clear()}
            val nextDue=due.keys.associateWith{armedAt+PerformanceCadence.initialOffset(it)}.toMutableMap()
            val task=object:Runnable{
                override fun run(){
                if(telemetry.currentId()!=id)return
                val now=SystemClock.elapsedRealtime()
                val groups=due.keys.filter{now>=nextDue.getValue(it)}
                if(groups.isEmpty()){scheduleTelemetry(generation,id,(nextDue.values.minOrNull()?:now)-now,this);return}
                for(group in groups)nextDue[group]=now+due.getValue(group)
                try{
                    val batchStarted=SystemClock.elapsedRealtime()
                    val results=try{hardware.recordingSnapshots(groups,reportSampling=true)}finally{telemetry.noteBatch(id,SystemClock.elapsedRealtime()-batchStarted)}
                    for((group,raw) in groups.zip(results)){
                        if(telemetry.currentId()!=id)break
                        if(raw==null){telemetry.fail(id);continue}
                        recordingHardwareCache[group]=raw
                        if(group=="processor")processorSample=raw
                        if(group=="battery")batterySample=raw
                        val sample=if(group=="battery")JSONObject(raw.toString()).also{
                            it.optJSONObject("values")?.remove("cpuTemperature")
                            it.optJSONObject("values")?.remove("gpuTemperature")
                        }else raw
                        telemetry.sample(id,sample.optLong("sampledAt",SystemClock.elapsedRealtime()),sample)
                    }
                }catch(_:Exception){telemetry.fail(id)}
                finally{
                    val delay=(nextDue.values.minOrNull()?:now)-SystemClock.elapsedRealtime()
                    // No fixed 250ms idle wake-ups; no catch-up loop after a slow batch.
                    scheduleTelemetry(generation,id,delay.coerceAtLeast(25L),this)
                }
                }
            }
            scheduleTelemetry(generation,id,0L,task)
        }
        val pkg=record.optString("packageName")
        if(telemetry.currentId()==id&&metadataPackage!=pkg&&pkg.isNotBlank()){metadataPackage=pkg;telemetry.updateMetadata(id,recordingMetadata(pkg))}
        // Checkpoint attribution follows the measured package, not the focused window.
        // Do not report stale, paused, disconnected or post-recording app observations.
        val current=checkpoint.readOnlyJson()
        val target=current.optString("packageName").takeUnless{it.isBlank()||it=="null"}
        val sampledAt=current.optLong("sampledAtNs",0L)
        val sampleAge=System.nanoTime()-sampledAt
        val observed=target?.takeIf{!terminal&&sampledAt>0L&&sampleAge in 0L..2_000_000_000L&&
            current.optString("state") in setOf("monitoring","idle")&&
            (!current.optBoolean("automatic")||it==current.optString("foregroundPackage"))}
        telemetry.advance(id,record.optLong("recordingElapsedMs",0),terminal,observed.orEmpty())
        if(terminal)cancelTelemetrySchedule()
    }

    fun hardwareDetails(group: String, promise: QpeResult) {
        try { metricsWorker.execute {
            try {
                val now=SystemClock.elapsedRealtime()
                val active=telemetry.currentId()!=null
                val cached=if(active)recordingHardwareCache[group]?.takeIf{
                    now-it.optLong("sampledAt",-10000L) in 0L..((PerformanceCadence.groups[group]?:1000L)+1000L)
                }else if(group=="battery")batterySample?.takeIf{now-it.optLong("sampledAt",-10000L) in 0L..1000L}else null
                // Keep explicit dashboard requests usable; do not retry a failed
                // privileged batch through the dashboard while recording.
                val reading=cached?:if(active)hardware.snapshot(group,recording=true)else readHardware(group)
                promise.resolve(reading.toString())
            }
            catch(error:Exception) { promise.reject("HARDWARE",error) }
        } } catch(error:Exception) { promise.reject("CLOSED",error) }
    }

    fun resourceDiagnostics(promise:QpeResult){
        try{providerStatusWorker.execute{
            try{
                val out=JSONObject().put("appPssMiB",android.os.Debug.getPss().takeIf{it>0}?.let{it/1024.0}?:JSONObject.NULL)
                    .put("appCpuSeconds",android.os.Process.getElapsedCpuTime()/1000.0)
                try{
                    val engine=QpeProcess.call(context,"engine.resource")
                    out.put("enginePssMiB",engine.getDouble("pss",0.0).takeIf{it>0}?:JSONObject.NULL)
                        .put("engineCpuSeconds",engine.getDouble("cpu",0.0))
                }catch(_:Exception){}
                if(DaemonProvider.selected(context)){
                    try{
                        val remote=JSONObject(DaemonClient(context).call("resource",timeoutOverrideMs=2500))
                        out.put("daemonPssMiB",remote.opt("pssMiB")?:JSONObject.NULL).put("daemonCpuSeconds",remote.opt("cpuSeconds")?:JSONObject.NULL)
                    }catch(_:Exception){}
                }
                promise.resolve(out.toString())
            }catch(e:Exception){promise.reject("RESOURCE_DIAGNOSTICS",e)}
        }}catch(e:Exception){promise.reject("CLOSED",e)}
    }
    fun deviceDiagnostics(promise: QpeResult) {
        try { metricsWorker.execute {
            try {
                val data=metrics.snapshot()
                if(data.isNull("cpuUsage"))try{
                    val cached=DashboardCpuPolicy.valid(processorSample,SystemClock.elapsedRealtime())
                    val sample=if(cached==null&&telemetry.currentId()==null)readHardware("processor")else null
                    val cpu=cached?:DashboardCpuPolicy.valid(sample,SystemClock.elapsedRealtime())
                    if(cpu!=null)data.put("cpuUsage",cpu)
                }catch(_:Exception){}
                promise.resolve(data.toString())
            }
            catch (error: Exception) { promise.reject("DEVICE_DIAGNOSTICS", error) }
        } } catch (error: Exception) { promise.reject("CLOSED", error) }
    }

    fun overlaySettings(promise: QpeResult) = submitCheckpoint(promise) {
        JSONObject(OverlaySettings.load(context).json()).put("permitted", Settings.canDrawOverlays(context)).toString()
    }

    fun saveOverlaySettings(raw: String, promise: QpeResult) = submitCheckpoint(promise) {
        val config = OverlaySettings.parse(raw)
        OverlaySettings.save(context, config)
        JSONObject(config.json()).put("permitted", Settings.canDrawOverlays(context)).toString()
    }

    fun requestOverlayPermission(promise: QpeResult) {
        main.post {
            try {
                if (!Settings.canDrawOverlays(context)) {
                    val activity = currentActivity ?: error("Open QTools first")
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                }
                promise.resolve("Grant display over other apps, then return to QTools.")
            } catch (error: Exception) { promise.reject("OVERLAY_PERMISSION", error) }
        }
    }

    fun connectionStatus(promise: QpeResult) {
        try {
            val connected = try{Shizuku.pingBinder()}catch(_:Exception){false}
            val authorized=connected&&try{isAuthorized()}catch(_:Exception){false}
            promise.resolve(JSONObject().put("connected",connected)
                .put("authorized",authorized).put("provider",if(DaemonProvider.selected(context))"daemon" else "shizuku").toString())
        } catch (error: Exception) { promise.reject("SHIZUKU",error) }
    }

    fun status(promise: QpeResult) {
        try {
            promise.resolve(when {
                !Shizuku.pingBinder() -> "Shizuku connection unavailable. Check that Shizuku is running."
                isAuthorized() -> "Shizuku connected and authorized"
                else -> "Shizuku connected; permission required"
            })
        } catch (error: Exception) {
            promise.reject("SHIZUKU", error)
        }
    }

    fun authorize(promise: QpeResult) {
        try {
            when {
                !Shizuku.pingBinder() -> promise.reject("OFFLINE", "Start Shizuku first")
                isAuthorized() -> promise.resolve("Already authorized")
                else -> {
                    Shizuku.requestPermission(101)
                    promise.resolve("Permission requested. Grant access, then check status.")
                }
            }
        } catch (error: Exception) {
            promise.reject("PERMISSION", error)
        }
    }

    // Only explicit Domain activation waits for a permission result. Ordinary
    // Shizuku authorization retains its original non-blocking behavior.
    fun authorizeDomainActivation(promise:QpeResult){
        main.post{
            if(bridge==null){promise.reject("CLOSED","QTools UI closed");return@post}
            if(domainPermissionCancel!=null){promise.reject("BUSY","Shizuku permission request already pending");return@post}
            try{
                if(!Shizuku.pingBinder()){promise.reject("OFFLINE","Start Shizuku first");return@post}
                if(isAuthorized()){promise.resolve(true);return@post}
                val code=nextDomainPermissionCode++
                var completed=false
                lateinit var listener:Shizuku.OnRequestPermissionResultListener
                lateinit var timeout:Runnable
                fun finish(granted:Boolean){
                    if(completed)return
                    completed=true
                    main.removeCallbacks(timeout)
                    Shizuku.removeRequestPermissionResultListener(listener)
                    domainPermissionCancel=null
                    promise.resolve(granted)
                }
                listener=Shizuku.OnRequestPermissionResultListener{requestCode,result->
                    if(requestCode==code)main.post{finish(result==PackageManager.PERMISSION_GRANTED)}
                }
                timeout=Runnable{finish(false)}
                domainPermissionCancel={finish(false)}
                try{
                    Shizuku.addRequestPermissionResultListener(listener)
                    main.postDelayed(timeout,30_000L)
                    Shizuku.requestPermission(code)
                }catch(_:Exception){finish(false)}
            }catch(e:Exception){promise.reject("PERMISSION",e)}
        }
    }

    fun timeStats(packageName: String, promise: QpeResult) = withService(promise) {
        check(!checkpoint.isActive()) { "Stop monitoring before TimeStats diagnostics." }
        it.timeStats(packageName)
    }

    fun layers(promise: QpeResult) = withService(promise) {
        check(!checkpoint.isActive()) { "Stop monitoring before listing layers." }
        val dump = it.layers()
        if (dump.length > 24000) dump.take(24000) + "\n[Output truncated]" else dump
    }

    fun captureFrameTimes(packageName: String, promise: QpeResult) =
        withService(promise) {
            check(!checkpoint.isActive()) { "Stop monitoring before manual capture." }
            it.captureFrameTimes(packageName.trim())
        }

    private data class Launchable(val pkg: String, val label: String, val game: Boolean)

    @Suppress("DEPRECATION")
    private fun launchables(): List<Launchable> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .mapNotNull { result ->
                val app = result.activityInfo?.applicationInfo ?: return@mapNotNull null
                if (app.packageName == context.packageName) return@mapNotNull null
                val game = (Build.VERSION.SDK_INT >= 26 && app.category == ApplicationInfo.CATEGORY_GAME) ||
                    (app.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                Launchable(app.packageName, app.loadLabel(pm).toString(), game)
            }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    }

    fun listLaunchableApps(promise: QpeResult) = submitCheckpoint(promise) {
        JSONArray(launchables().map {
            JSONObject().put("packageName", it.pkg).put("label", it.label).put("game", it.game)
        }).toString()
    }

    private fun includedGames(): Set<String> =
        context.getSharedPreferences("qtools_games", android.content.Context.MODE_PRIVATE)
            .getStringSet("extra_games", emptySet())?.toSet().orEmpty()

    fun getIncludedGames(promise: QpeResult) = submitCheckpoint(promise) {
        JSONArray(includedGames().sorted()).toString()
    }

    fun saveIncludedGames(raw: String, promise: QpeResult) = submitCheckpoint(promise) {
        check(!checkpoint.isActive()) { "Stop monitoring before changing included games." }
        val values = JSONArray(raw)
        val requested = (0 until values.length()).map { values.getString(it) }.toSet()
        val allowed = launchables().filter { !it.game }.map { it.pkg }.toSet()
        val next = requested.intersect(allowed)
        check(context.getSharedPreferences("qtools_games", android.content.Context.MODE_PRIVATE)
            .edit().putStringSet("extra_games", next).commit()) { "Could not save game library." }
        JSONArray(next.sorted()).toString()
    }

    fun listHistory(offset: Int, promise: QpeResult) = submitCheckpoint(promise) { historyStore.list(offset) }

    fun historyDetail(id: String, promise: QpeResult) = submitCheckpoint(promise) { historyStore.detail(id) }

    fun exportSession(id:String,format:String,promise:QpeResult,presentation:String?=null){
        try { worker.execute {
            try {
                val item=JSONObject(QpeMonitorRpc.client(context,"historyDetail",Bundle().apply{putString("id",id)}) as String)
                exportWorker.execute {
                    try {
                        val file=ReportExport.write(context,item,format,presentation)
                        main.post {
                            try {
                                val activity=currentActivity?:error("Open QTools to share the report")
                                val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".exports",file)
                                val type=when(format){"json"->"application/json";"csv"->"text/csv";"pdf"->"application/pdf";else->"image/png"}
                                val intent=Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM,uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                intent.clipData=android.content.ClipData.newRawUri("QTools report",uri)
                                activity.startActivity(Intent.createChooser(intent,"Export QTools report"))
                                promise.resolve("Share sheet opened")
                            }catch(e:Exception){promise.reject("EXPORT",e)}
                        }
                    }catch(e:Exception){promise.reject("EXPORT",e)}
                }
            }catch(e:Exception){promise.reject("EXPORT",e)}
        } }catch(e:Exception){promise.reject("CLOSED",e)}
    }

    fun saveSessionNote(id:String,note:String,promise:QpeResult)=submitCheckpoint(promise){
        historyStore.saveNote(id,note.take(2000))
        "Saved"
    }

    fun deleteHistory(id: String, promise: QpeResult) = submitCheckpoint(promise) {
        historyStore.delete(id)
        "Deleted"
    }

    fun appIcon(packageName: String, promise: QpeResult) {
        try { iconWorker.execute {
            try { promise.resolve(renderAppIcon(packageName)) }
            catch (error: Exception) { promise.reject("ICON", error) }
        } } catch (error: Exception) { promise.reject("CLOSED", error) }
    }

    private fun renderAppIcon(packageName: String): String {
        val drawable = context.packageManager.getApplicationIcon(packageName)
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        return try {
            drawable.setBounds(0, 0, 64, 64)
            drawable.draw(Canvas(bitmap))
            val bytes = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
            "data:image/png;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        } finally { bitmap.recycle() }
    }

    private fun persistRecording(raw: JSONObject?, interrupted: Boolean = false) {
        val record = raw ?: return
        val id = record.optString("id")
        if (id.isBlank() || id == savedFinalId) return
        val terminal = interrupted || !record.optBoolean("active")
        // Avoid overwriting renamed completed sessions or repeating notifications after a bridge restart.
        if(terminal)try{if(historyStore.isCompleted(id)){savedFinalId=id;historyError=null;return}}catch(_:Exception){}
        updateTelemetry(record,terminal)
        val now = SystemClock.elapsedRealtime()
        if (!terminal && id == lastRecordingId && now - lastRecordingWrite < PerformanceCadence.HISTORY_MS) return
        try {
            val status = if (interrupted && record.optBoolean("active")) "interrupted" else record.optString("historyStatus", "completed")
            // Empty explicitly requested recordings remain visible, with unavailable FPS.
            val copy = JSONObject(record.toString()).put("active", !terminal).put("historyStatus", status)
            if(interrupted&&record.optBoolean("active"))copy.put("stopReason","connection_interrupted")
            telemetry.snapshot(id)?.let { copy.put("telemetry",it) }
            val pages=mutableListOf<JSONObject>()
            if(copy.optInt("detailVersion") in 1..2){
                val through=copy.optInt("detailThrough").coerceIn(0,RecordingTimeline.detailLimit(copy.optInt("detailVersion")))
                var cursor=historyStore.detailThrough(id).coerceIn(0,through)
                val source=monitorRemote
                if(source!=null&&!interrupted&&status!="interrupted"){
                    try{
                        while(cursor<through){
                            val until=minOf(through,cursor+RecordingTimeline.PAGE)
                            val page=JSONObject(source.recordingDetail(id,cursor,until))
                            check(page.getString("id")==id&&page.getInt("from")==cursor&&page.getInt("until")==until){"Invalid recording detail page"}
                            val rows=page.getJSONArray("points")
                            check(rows.length()<=until-cursor){"Oversized recording detail"}
                            var previous=cursor-1
                            for(i in 0 until rows.length()){
                                val p=rows.getJSONArray(i);val index=p.getInt(0)
                                check(p.length() in 10..11&&index in cursor until until&&index>previous&&p.getLong(1)>0&&p.getDouble(2)>0){"Invalid recording detail row"}
                                previous=index
                            }
                            pages.add(page);cursor=until
                        }
                    }catch(_:Exception){ /* Preserve compact history and retry detail on the next checkpoint. */ }
                }
                copy.put("detailStoredThrough",cursor)
            }
            copy.put("previousHistoryWriteMs",lastHistoryWriteMs)
            val writeStarted=SystemClock.elapsedRealtime()
            historyStore.saveRecording(copy, status,pages)
            lastHistoryWriteMs=SystemClock.elapsedRealtime()-writeStarted
            // Never discard daemon data before the transaction has committed.
            if((pages.isNotEmpty()||terminal)&&copy.optInt("detailVersion") in 1..2&&copy.optInt("detailStoredThrough")>0){
                try{monitorRemote?.acknowledgeRecordingDetail(id,copy.getInt("detailStoredThrough"))}catch(_:Exception){}
            }
            lastRecordingId = id; lastRecordingWrite = now
            if (terminal) {
                savedFinalId = id
                telemetry.releaseSaved(id)
                if(status=="completed")try{iconWorker.execute{CompletionNotice.post(context,copy)}}catch(_:Exception){}
            }
            historyError = null
        } catch (error: Exception) {
            historyError = "Session history: " + (error.message ?: error.javaClass.simpleName)
        }
    }

    private fun overlaySnapshot():String{
        val full=checkpoint.readOnlyJson()
        val result=JSONObject()
        for(key in listOf("state","packageName","foregroundPackage","sampledAtNs","fps","average","low","low5","frameTimes"))result.put(key,full.opt(key)?:JSONObject.NULL)
        full.optJSONObject("recording")?.let{r->result.put("recording",JSONObject().put("active",r.optBoolean("active")).put("recordingElapsedMs",r.optLong("recordingElapsedMs")))}
        return result.toString()
    }
    private fun compactSnapshot(): String {
        val j = JSONObject(checkpoint.current())
        j.optJSONObject("recording")?.let { it.remove("points"); it.remove("frameTimes"); it.remove("appStats"); it.remove("frameStatistics") }
        return j.toString()
    }

    private fun persistCheckpoint(interrupted: Boolean = false) {
        persistRecording(checkpoint.readOnlyJson().optJSONObject("recording"), interrupted)
    }

    private fun recordingCommand(minutes: Int): String {
        val remote = monitorRemote ?: error("Start FPS monitoring first")
        check(remoteReady(remote))
        val id=checkpoint.readOnlyJson().optString("monitorId")
        if(remote is DaemonFpsProxy&&MonitorRecovery.validId(id))check(DaemonClient(context).status(2500).optString("monitorId")==id){"Daemon monitor session changed"}
        if (minutes >= 0) {
            // Flush the last completed record before replacing it.
            val current = JSONObject(remote.monitorSnapshot()).optJSONObject("recording")
            persistRecording(current)
            check(current == null || current.optBoolean("active") || savedFinalId == current.optString("id")) {
                "Previous recording could not be saved. Retry after storage is available."
            }
            check(current?.optBoolean("active") != true) { "Recording already active" }
        }
        val result = if (minutes < 0) remote.recordingStop() else remote.recordingStart(minutes)
        val record = if (result == "null") null else JSONObject(result)
        persistRecording(record)
        val updated = JSONObject(checkpoint.current()).put("recording", record ?: JSONObject.NULL)
        checkpoint.record(updated.toString())
        OverlayRuntime.publish(overlayToken, overlaySnapshot())
        return JSONObject(compactSnapshot()).put("historyError",historyError ?: JSONObject.NULL)
            .put("appCpuMs",appCpuMs() ?: JSONObject.NULL).toString()
    }

    fun controlRecording(minutes: Int, promise: QpeResult) = submitCheckpoint(promise) { recordingCommand(minutes) }

    fun startSystemMonitoring(promise: QpeResult) = withMonitorStart(promise) { remote ->
        check(Settings.canDrawOverlays(context)) { "Grant overlay permission first." }
        check(!checkpoint.isActive()) { "Stop the current monitor first." }
        persistCheckpoint()
        val last = checkpoint.readOnlyJson().optJSONObject("recording")
        check(last == null || savedFinalId == last.optString("id")) { "Previous recording could not be saved. Free storage and retry." }
        val previous = OverlaySettings.load(context)
        val response = remote.startSystemMonitoring()
        try {
            OverlaySettings.save(context, previous.copy(enabled = previous.enabled || !previous.secondary.enabled))
            beginCheckpoint(remote, response)
        } catch (error: Exception) {
            OverlaySettings.save(context, previous)
            try { remote.stopMonitoring() } catch (_: Exception) {}
            throw error
        }
    }

    fun startAutoMonitoring(extras: Set<String>, promise: QpeResult) {
        withMonitorStart(promise) { remote ->
            val apps = launchables()
            val games = apps.filter { it.game || it.pkg in extras }.map { it.pkg }.toTypedArray()
            beginCheckpoint(remote, remote.startAutoMonitoring(games))
        }
    }

    fun startOverlayMonitoring(extras: Set<String>, promise: QpeResult) {
        withMonitorStart(promise) { remote ->
            check(Settings.canDrawOverlays(context)) { "Grant overlay permission first." }
            val previous = OverlaySettings.load(context)
            if (monitorRemote != null && checkpoint.isActive()) {
                val current = refreshCheckpoint()
                check(checkpoint.isActive()) { "Monitoring ended. Tap Enable overlay again to start a new session." }
                OverlaySettings.save(context, previous.copy(enabled = true))
                current
            } else {
                val games = launchables().filter { it.game || it.pkg in extras }.map { it.pkg }.toTypedArray()
                require(games.isNotEmpty()) { "No games found. Add an installed game first." }
                val response = remote.startAutoMonitoring(games)
                try {
                    OverlaySettings.save(context, previous.copy(enabled = true))
                    beginCheckpoint(remote, response)
                } catch (error: Exception) {
                    OverlaySettings.save(context, previous)
                    try { remote.stopMonitoring() } catch (_: Exception) {}
                    throw error
                }
            }
        }
    }

    fun startMonitoring(packageName: String, promise: QpeResult) =
        withMonitorStart(promise) { remote ->
            beginCheckpoint(remote, remote.startMonitoring(packageName.trim()))
        }

    private fun withMonitorStart(promise:QpeResult,call:(IQToolsService)->String)=withService(promise){remote->
        DaemonProvider.beginGame()
        try{call(remote)}finally{DaemonProvider.endGame()}
    }

    private fun beginCheckpoint(remote: IQToolsService, response: String, launchService:Boolean=true): String {
        context.getSharedPreferences("qtools_overlay", android.content.Context.MODE_PRIVATE).edit().remove("last_error").apply()
        val started = checkpoint.record(response)
        appCpuStartMs = android.os.Process.getElapsedCpuTime()
        appCpuEndMs = null
        lastRecordingWrite = 0L
        lastHistoryWriteMs = 0L
        lastRecordingId = ""
        checkpointTask?.cancel(false)
        monitorRemote = remote
        rememberRecovery(remote,true)
        val token = OverlayRuntime.begin(overlaySnapshot(), { requestedToken ->
            // Explicit notification stop must invalidate the recovery marker before queued IPC.
            if(OverlayRuntime.reading?.token==requestedToken)recoveryPrefs.edit().clear().commit()
            try { worker.execute { if (overlayToken == requestedToken) stopSession() } }
            catch (_: Exception) {}
        }, { requestedToken, minutes ->
            try { worker.execute {
                if (overlayToken == requestedToken) try { recordingCommand(minutes) }
                catch (error: Exception) { historyError = error.message ?: "Recording command failed" }
            } } catch (_: Exception) {}
        })
        overlayToken = token
        try {
            if(launchService)context.startForegroundService(Intent(context, FpsOverlayService::class.java)
                .setAction(FpsOverlayService.ACTION_START).putExtra("token", token))
            checkpointTask = worker.scheduleWithFixedDelay({ refreshCheckpoint() }, 0, PerformanceCadence.CHECKPOINT_MS, TimeUnit.MILLISECONDS)
        } catch (error: Exception) {
            context.getSharedPreferences("qtools_overlay", android.content.Context.MODE_PRIVATE).edit()
                .putString("last_error", "Service launch: " + error.javaClass.simpleName + ": " + error.message).apply()
            stopSession()
            throw error
        }
        return started
    }

    fun monitorSnapshot(promise: QpeResult) {
        submitCheckpoint(promise) {
            if (!checkpoint.isActive()) persistCheckpoint()
            JSONObject(compactSnapshot()).put("overlayError", context.getSharedPreferences("qtools_overlay", android.content.Context.MODE_PRIVATE).getString("last_error", null) ?: JSONObject.NULL)
                .put("historyError", historyError ?: JSONObject.NULL)
                .put("appCpuMs", appCpuMs() ?: JSONObject.NULL).toString()
        }
    }

    fun stopMonitoring(promise: QpeResult) {
        submitCheckpoint(promise) { stopSession(); JSONObject(compactSnapshot()).put("historyError", historyError ?: JSONObject.NULL).put("appCpuMs", appCpuMs() ?: JSONObject.NULL).toString() }
    }

    private fun stopSession(): String {
        clearRecovery()
        val remote = monitorRemote
        if (remote != null) {
            try {
                check(remoteReady(remote))
                val id=checkpoint.readOnlyJson().optString("monitorId")
                if(remote is DaemonFpsProxy&&MonitorRecovery.validId(id)){
                    val status=DaemonClient(context).status(2500)
                    check(status.optString("monitorId")==id){"Daemon monitor session changed"}
                }
                checkpoint.record(remote.stopMonitoring())
                persistCheckpoint()
            } catch (_: Exception) {
                checkpoint.disconnect()
                persistCheckpoint(true)
            } finally {
                endCheckpointPolling()
            }
        }
        return checkpoint.current()
    }

    private fun <T : Any> submitCheckpoint(promise: QpeResult, action: () -> T) {
        try {
            worker.execute {
                try { promise.resolve(action()) }
                catch (error: Exception) { promise.reject("MONITOR", error) }
            }
        } catch (error: Exception) {
            promise.reject("CLOSED", error)
        }
    }

    private fun refreshCheckpoint(): String {
        val remote = monitorRemote ?: return checkpoint.current()
        try {
            check(remoteReady(remote))
            val raw=remote.monitorSnapshot()
            val previousId=checkpoint.readOnlyJson().optString("monitorId")
            if(remote is DaemonFpsProxy&&MonitorRecovery.validId(previousId)){
                check(JSONObject(raw).optString("monitorId")==previousId){"Daemon monitor session changed"}
            }
            checkpoint.record(raw)
            rememberRecovery(remote,false)
            OverlayRuntime.publish(overlayToken, overlaySnapshot())
            persistCheckpoint()
            if (!checkpoint.isActive()) endCheckpointPolling() else requestOverlayHardware()
        } catch (_: Exception) {
            checkpoint.disconnect()
            persistCheckpoint(true)
            endCheckpointPolling()
        }
        return checkpoint.current()
    }

    private fun endCheckpointPolling() {
        clearRecovery()
        if (appCpuStartMs > 0 && appCpuEndMs == null) appCpuEndMs = android.os.Process.getElapsedCpuTime()
        cancelTelemetrySchedule()
        checkpointTask?.cancel(false)
        checkpointTask = null
        monitorRemote = null
        OverlayRuntime.clear(overlayToken)
        overlayToken = 0L
        releaseIdleBinding()
    }

    private fun releaseIdleBinding(){
        if(QpeProcess.isEngine(context)&&!checkpoint.isActive())main.post{
            if(bridge==null&&OverlayRuntime.reading==null&&pending==null){
                try{Shizuku.unbindUserService(args,connection,true)}catch(_:Exception){}
                service=null
            }
        }
    }
    private fun clearRecovery(){
        recoveryPrefs.edit().clear().commit()
        lastRecoveryWrite=0L
    }
    private fun rememberRecovery(remote:IQToolsService,force:Boolean){
        val now=SystemClock.elapsedRealtime()
        if(!force&&now-lastRecoveryWrite<4000)return
        val id=checkpoint.readOnlyJson().optString("monitorId")
        if(remote is DaemonFpsProxy&&checkpoint.isActive()&&MonitorRecovery.validId(id)){
            if(recoveryPrefs.edit().putString("id",id).putLong("elapsed",now).commit())lastRecoveryWrite=now
        }else if(force)clearRecovery()
    }
    // Only a system-restarted sticky service calls this. Never start a new privileged session here.
    fun recoverExisting(done:(Long)->Unit){
        try{worker.execute{
            var token=0L
            try{
                val live=OverlayRuntime.reading
                if(live!=null&&checkpoint.isActive())token=live.token
                else{
                    val id=recoveryPrefs.getString("id",null).orEmpty()
                    val saved=recoveryPrefs.getLong("elapsed",-1)
                    check(DaemonProvider.selected(context)&&MonitorRecovery.fresh(id,saved,SystemClock.elapsedRealtime())){"No recoverable live daemon session"}
                    val client=DaemonClient(context)
                    val status=client.status(2500)
                    check(status.optBoolean("monitoring")&&status.optString("monitorId")==id){"Prior monitor ended or changed"}
                    val remote=DaemonFpsProxy(client)
                    val raw=remote.monitorSnapshot()
                    check(JSONObject(raw).optString("monitorId")==id&&OverlayRuntime.active(raw)){"Prior monitor ended"}
                    beginCheckpoint(remote,raw,false)
                    token=overlayToken
                }
            }catch(e:Exception){
                clearRecovery()
                context.getSharedPreferences("qtools_overlay",android.content.Context.MODE_PRIVATE).edit()
                    .putString("last_error","Session recovery: "+(e.message?:"unavailable")).apply()
            }
            val result=token;main.post{done(result)}
        }}catch(_:Exception){main.post{done(0L)}}
    }

    private fun isAuthorized() = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    private fun remoteReady(remote:IQToolsService)=remote is DaemonFpsProxy||(Shizuku.pingBinder()&&isAuthorized()&&remote.asBinder().isBinderAlive)
    // Status probes must not block FPS checkpoints or acquire a mutation gate.
    fun selectedProviderStatus(promise:QpeResult){
        if(closed){promise.reject("CLOSED","QTools module closed");return}
        if(!providerStatusBusy.compareAndSet(false,true)){
            promise.reject("BUSY","Provider status check already in progress");return
        }
        try{providerStatusWorker.execute{
            var result:String?=null
            var failure:Exception?=null
            try{
                val daemon=DaemonProvider.selected(context)
                var statusFailure:ProviderProbePolicy.Failure?=null
                val connected=if(daemon)try{DaemonClient(context).status(5000);true}catch(e:Exception){statusFailure=ProviderProbePolicy.classify(e);false}
                    else try{Shizuku.pingBinder()}catch(_:Exception){false}
                val authorized=connected&&(daemon||try{isAuthorized()&&Shizuku.getUid()==2000}catch(_:Exception){false})
                check(!closed&&daemon==DaemonProvider.selected(context)){"Provider changed or module closed; refresh status"}
                val out=JSONObject().put("provider",if(daemon)"daemon" else "shizuku").put("connected",connected)
                    .put("authorized",authorized).put("uid",if(authorized)2000 else JSONObject.NULL)
                statusFailure?.let{out.put("reason",it.reason).put("detail",it.detail)}
                result=out.toString()
            }catch(e:Exception){failure=e}
            finally{providerStatusBusy.set(false)}
            if(failure!=null)promise.reject("PROVIDER_STATUS",failure)else promise.resolve(result)
        }}catch(e:Exception){providerStatusBusy.set(false);promise.reject("PROVIDER_STATUS",e)}
    }
    fun monitorConnectionStatus(promise:QpeResult)=submitCheckpoint(promise){
        val daemon=DaemonProvider.selected(context)
        val connected=if(daemon)try{DaemonClient(context).status();true}catch(_:Exception){false}else Shizuku.pingBinder()
        JSONObject().put("provider",if(daemon)"daemon" else "shizuku").put("connected",connected).put("authorized",connected&&(daemon||isAuthorized())).toString()
    }
    private fun activationBridgeState():String=try{
        when{
            !Shizuku.pingBinder()->"offline"
            !isAuthorized()->"permission"
            Shizuku.getUid()!=2000->"wrong_uid"
            else->"ready"
        }
    }catch(_:Exception){"offline"}
    fun prepareCommandActivation(mode:String,promise:QpeResult,foreground:()->Boolean)=submitCheckpoint(promise){
        activationForeground(foreground)
        check(!checkpoint.isActive()&&monitorRemote==null){"Stop FPS monitoring before activating"}
        ManualDomainActivation.prepare(context,mode)
    }
    fun cancelCommandActivation(promise:QpeResult)=submitCheckpoint(promise){ManualDomainActivation.cancel(context)}
    fun daemonStatus(promise:QpeResult)=submitCheckpoint(promise){
        val out=try{DaemonClient(context).status(2500).put("connected",true)}catch(e:DaemonUpdatePending){JSONObject().put("connected",false).put("updatePending",true).put("error",(e.message?:"Automatic Domain update pending").take(200))}catch(_:java.io.FileNotFoundException){JSONObject().put("connected",false).put("error","No activation key yet")}catch(e:Exception){JSONObject().put("connected",false).put("error",(e.message?:e.javaClass.simpleName).take(200))}
        out.put("selected",DaemonProvider.selected(context)).put("activationBridge",activationBridgeState()).put("commandActivation",ManualDomainActivation.status()).toString()
    }
    fun selectDaemon(enabled:Boolean,promise:QpeResult)=submitCheckpoint(promise){
        check(!checkpoint.isActive()&&monitorRemote==null){"Stop FPS monitoring before switching"}
        val previous=DaemonProvider.selected(context)
        if(previous==enabled)return@submitCheckpoint "Provider unchanged"
        val daemon=if(enabled)DaemonClient(context).status() else try{DaemonClient(context).status()}catch(_:Exception){null}
        check(daemon?.optBoolean("monitoring")!=true){"Prior daemon monitor is still active; wait for its lease to expire"}
        DaemonProvider.set(context,enabled,!enabled&&daemon==null)
        if(!enabled&&daemon==null)"Provider saved. Allow 20 seconds before starting FPS." else "Provider saved"
    }
    private fun stopDaemonInternal(rotate:Boolean):String {
        check(!checkpoint.isActive()&&monitorRemote==null){"Stop FPS monitoring first"}
        ManualDomainActivation.invalidatePending(context)
        DaemonProvider.beginGame()
        try{
            DaemonClient(context).call("stop")
            lastDaemonLaunch=Long.MIN_VALUE
            if(rotate)DaemonKey.clearAfterStop(context)
            return if(rotate)"Stop acknowledged; activation key cleared. Generate a new key when needed." else "Stop acknowledged. Refresh status to confirm."
        }finally{DaemonProvider.endGame()}
    }
    fun stopDaemon(promise:QpeResult)=submitCheckpoint(promise){stopDaemonInternal(false)}
    fun rotateDaemonKey(promise:QpeResult)=submitCheckpoint(promise){stopDaemonInternal(true)}
    fun forceStopDaemons(consent:Boolean,promise:QpeResult,foreground:()->Boolean,viaWireless:Boolean=false)=submitCheckpoint(promise){
        check(consent){"Explicit force-stop consent required"}
        activationForeground(foreground)
        check(android.os.Process.myUid()/100000==0){"Only the Android owner profile is supported"}
        if(!viaWireless)check(activationBridgeState()=="ready"){"Start and authorize Shizuku in ADB shell mode first"}
        ManualDomainActivation.invalidatePending(context)
        DaemonProvider.beginGame()
        try{
            // This is intentionally independent of the daemon protocol and key.
            val result=if(viaWireless)WirelessAdbTransport.connected(context){conn->
                activationForeground(foreground);WirelessAdbTransport.recover(context,conn)
            }else{
                val service=activationAccess.get()
                activationForeground(foreground)
                JSONObject(service.stopAllDaemons())
            }
            check(result.getInt("remaining")==0){"Daemon recovery incomplete"}
            lastDaemonLaunch=Long.MIN_VALUE
            if(monitorRemote is DaemonFpsProxy){
                try{checkpoint.disconnect();persistCheckpoint(true)}
                catch(e:Exception){historyError=e.message?:"Interrupted recording could not be saved"}
                finally{endCheckpointPolling()}
            }
            val count=result.getInt("stopped")
            if(count==0)"No QTools daemon processes found. You can try Start daemon." else "Stopped "+count+" QTools daemon process(es). You can start the new daemon now."
        }finally{
            activationAccess.disconnect()
            DaemonProvider.endGame()
        }
    }
    private fun activationForeground(foreground:()->Boolean){
        check(foreground()){"Open QTools in the foreground to activate"}
    }
    fun startDaemon(promise:QpeResult,foreground:()->Boolean,viaWireless:Boolean=false)=submitCheckpoint(promise){
        activationForeground(foreground)
        check(android.os.Process.myUid()/100000==0){"Only the Android owner profile is supported"}
        check(android.os.Build.VERSION.SDK_INT>=26){"Daemon activation requires Android 8 or newer"}
        check(!checkpoint.isActive()&&monitorRemote==null){"Stop FPS monitoring before activating"}
        ManualDomainActivation.invalidatePending(context)
        DaemonProvider.beginGame()
        try{
            val client=DaemonClient(context)
            // Idempotent start: never spawn a second daemon if the current one authenticates.
            val existing=try{client.status(2500)}catch(e:DaemonUpdatePending){throw e}catch(_:Exception){null}
            if(existing!=null){
                check(!existing.optBoolean("monitoring")){"The daemon already has a monitor session; wait for its lease to expire"}
                activationForeground(foreground)
                DaemonProvider.selectActivated(context)
                return@submitCheckpoint existing.put("connected",true).put("selected",true).put("activationBridge",activationBridgeState()).toString()
            }
            val now=SystemClock.elapsedRealtime()
            check(lastDaemonLaunch==Long.MIN_VALUE||now-lastDaemonLaunch>=DaemonActivationPolicy.START_TIMEOUT_MS){"Previous activation is still settling; refresh status"}
            fun awaitDaemon():JSONObject{
                val deadline=SystemClock.elapsedRealtime()+DaemonActivationPolicy.START_TIMEOUT_MS
                var verified:JSONObject?=null
                var lastFailure="No authenticated response"
                while(foreground()&&SystemClock.elapsedRealtime()<deadline){
                    val remaining=deadline-SystemClock.elapsedRealtime()
                    if(remaining<=0)break
                    verified=try{client.status(minOf(2500L,remaining))}catch(e:Exception){lastFailure=e.message?:e.javaClass.simpleName;null}
                    if(verified!=null)break
                    val sleep=(deadline-SystemClock.elapsedRealtime()).coerceIn(0L,DaemonActivationPolicy.START_RETRY_MS)
                    if(sleep>0)Thread.sleep(sleep)
                }
                return checkNotNull(verified){"Daemon startup failed: "+lastFailure.take(200)+". Refresh status or use Recovery before retrying."}
            }
            if(viaWireless){
                WirelessAdbTransport.connected(context){conn->
                    activationForeground(foreground)
                    val key=DaemonKey.getOrCreate(context)
                    try{lastDaemonLaunch=SystemClock.elapsedRealtime();WirelessAdbTransport.launch(context,conn,key)}
                    finally{key.fill(0)}
                    val verified=awaitDaemon()
                    check(!verified.optBoolean("monitoring")){"Daemon already has a monitor session"}
                }
            }else{
                check(Shizuku.pingBinder()){"Start Shizuku first"}
                check(isAuthorized()){"Grant Shizuku access first"}
                check(Shizuku.getUid()==2000){"Shizuku must be started in ADB shell mode, not root mode"}
                val service=activationAccess.get()
                activationForeground(foreground)
                val key=DaemonKey.getOrCreate(context)
                try{lastDaemonLaunch=SystemClock.elapsedRealtime();service.launch(key)}
                finally{key.fill(0)}
                awaitDaemon()
                activationAccess.disconnectAndWait()
            }
            Thread.sleep(DaemonActivationPolicy.START_RETRY_MS)
            val ready=try{client.status(2500)}catch(e:Exception){error("Daemon connection lost after activation transport release: "+(e.message?:e.javaClass.simpleName))}
            check(!ready.optBoolean("monitoring")){"Daemon already has a monitor session"}
            activationForeground(foreground)
            DaemonProvider.selectActivated(context)
            ready.put("connected",true).put("selected",true).put("activationBridge",activationBridgeState())
                .put("wirelessActivation",viaWireless).toString()
        }finally{
            activationAccess.disconnect()
            DaemonProvider.endGame()
        }
    }

    fun disableDebugging(target:String,consent:Boolean,promise:QpeResult,foreground:()->Boolean)=submitCheckpoint(promise){
        check(consent){"Confirm debugging shutdown first"}
        activationForeground(foreground)
        DebuggingDisablePolicy.keys(target)
        check(android.os.Process.myUid()/100000==0){"Owner profile required"}
        check(!checkpoint.isActive()&&monitorRemote==null){"Stop FPS monitoring first"}
        DaemonProvider.beginGame()
        try{
            val client=DaemonClient(context)
            val previous=client.status(2500)
            check(!previous.optBoolean("monitoring")){"Stop FPS monitoring first"}
            activationForeground(foreground)
            // Do not reconnect to ADB, and never replay a write after an uncertain reply.
            val response=runCatching{JSONObject(client.call(DebuggingDisablePolicy.OP,JSONObject().put("target",target),25000))}
            val rows=response.getOrNull()?.optJSONArray("results")
            val deadline=SystemClock.elapsedRealtime()+5000
            var developer=WirelessAdbTransport.developer(context)
            var wireless=WirelessAdbTransport.debugging(context)
            while(!DebuggingDisablePolicy.complete(target,developer,wireless)&&SystemClock.elapsedRealtime()<deadline){
                Thread.sleep(200)
                developer=WirelessAdbTransport.developer(context);wireless=WirelessAdbTransport.debugging(context)
            }
            val active=try{client.status(2500);true}catch(_:Exception){false}
            val details=mutableListOf<String>()
            response.exceptionOrNull()?.let{details.add((it.message?:"Domain request failed").take(180))}
            if(rows==null&&response.isSuccess)details.add("Domain did not return shell readback")
            if(rows!=null)for(i in 0 until rows.length()){
                val row=rows.optJSONObject(i)?:continue
                val key=row.optString("key")
                if(key !in DebuggingDisablePolicy.keys(target))continue
                val label=if(key=="adb_wifi_enabled")"Wireless Debugging" else "Developer Options"
                val finalOn=if(key=="adb_wifi_enabled")wireless else developer
                val readback=if(row.isNull("after"))"unknown" else row.optString("after")
                val writeError=if(row.isNull("writeError"))"" else row.optString("writeError")
                val readError=if(row.isNull("readError"))"" else row.optString("readError")
                if(finalOn){
                    details.add(label+": shell readback "+readback+"; Android still reports On")
                    if(writeError.isNotBlank())details.add(writeError.take(180))
                    if(readError.isNotBlank())details.add(readError.take(180))
                }
            }
            JSONObject().put("developer",developer).put("debugging",wireless).put("connected",active)
                .put("complete",DebuggingDisablePolicy.complete(target,developer,wireless)&&active)
                .put("detail",details.distinct().joinToString(". ").take(600)).toString()
        }finally{DaemonProvider.endGame()}
    }

    private fun withService(promise: QpeResult, call: (IQToolsService) -> String) {
        main.post {
            if (closed) {
                promise.reject("CLOSED", "QTools module closed")
                return@post
            }
            if (pending != null) {
                promise.reject("BUSY", "Shizuku service connection pending")
                return@post
            }
            try {
                val request = ServiceRequest(promise, call)
                if(DaemonProvider.selected(context)){
                    dispatch(DaemonFpsProxy(DaemonClient(context)),request)
                    return@post
                }
                check(Shizuku.pingBinder() && isAuthorized()) { "Start Shizuku and grant permission first" }
                val remote = service
                if (remote != null && remote.asBinder().isBinderAlive) {
                    dispatch(remote, request)
                    return@post
                }
                pending = request
                Shizuku.bindUserService(args, connection)
                main.postDelayed({
                    if (pending === request) {
                        pending = null
                        promise.reject("TIMEOUT", "Shizuku service connection timed out")
                    }
                }, 10_000)
            } catch (error: Exception) {
                pending = null
                promise.reject("BIND_FAILED", error)
            }
        }
    }

    private fun dispatch(remote: IQToolsService, request: ServiceRequest) {
        try { worker.execute {
            try {
                check((remote is DaemonFpsProxy)==DaemonProvider.selected(context)){"Privilege provider changed; retry"}
                DaemonProvider.checkMonitorStart(context)
                request.promise.resolve(request.call(remote))
            } catch (error: Exception) {
                request.promise.reject("DUMP_FAILED", error)
            }finally{if(!checkpoint.isActive())releaseIdleBinding()}
        } } catch (error: Exception) { request.promise.reject("CLOSED",error) }
    }

}
