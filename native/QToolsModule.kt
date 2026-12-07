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

class QToolsModule(private val context: ReactApplicationContext) : ReactContextBaseJavaModule(context) {
    private class ServiceRequest(val promise: Promise, val call: (IQToolsService) -> String)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val iconWorker = Executors.newSingleThreadExecutor()
    private val exportWorker=Executors.newSingleThreadExecutor()
    // These fields belong to the worker thread, not the React Native UI.
    private val checkpoint = SessionCheckpoint()
    private val historyStore = HistoryStore(context)
    private var lastRecordingWrite = 0L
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
    @Volatile private var closed = false
    private val activationAccess=ToolsAccess(context,DaemonActivationService::class.java,"daemon_activation_v2"){IDaemonActivationService.Stub.asInterface(it)}
    private var lastDaemonLaunch=Long.MIN_VALUE
    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, QToolsService::class.java.name))
        .daemon(false)
        .processNameSuffix("qtools")
        .version(13)
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (closed) return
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

    override fun getName() = "QTools"

    private var folderRequest:Promise?=null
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
                main.post { try{context.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java).emit("qtools.openSession",null)}catch(_:Exception){} }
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
        override fun onHostResume(){applyAwake(awakeRequested)}
        override fun onHostPause(){applyAwake(false)}
        override fun onHostDestroy(){applyAwake(false);awakeRequested=false}
    }
    override fun initialize(){
        super.initialize()
        context.addActivityEventListener(activityEvents)
        context.addLifecycleEventListener(lifecycle)
    }
    @ReactMethod
    fun setScreenAwake(enabled:Boolean){main.post{awakeRequested=enabled;applyAwake(enabled&&context.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED)}}
    @ReactMethod
    fun consumeCompletedSession(promise:Promise){
        main.post {
            val intent=currentActivity?.intent
            val id=intent?.getStringExtra(CompletionNotice.EXTRA)
            intent?.removeExtra(CompletionNotice.EXTRA)
            promise.resolve(id?.takeIf{it.isNotBlank()})
        }
    }
    @ReactMethod
    fun getReportFolder(promise:Promise){try{promise.resolve(LocalReports.tree(context)?.toString())}catch(e:Exception){promise.reject("FOLDER",e)}}
    @ReactMethod
    fun chooseReportFolder(promise:Promise){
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
    @ReactMethod
    fun saveReportToDevice(id:String,format:String,promise:Promise){
        try{worker.execute{
            try{
                val item=JSONObject(historyStore.detail(id))
                val tree=LocalReports.tree(context)?:error("Select the QTools folder again")
                exportWorker.execute{
                    var temp:java.io.File?=null
                    try{
                        val generated=ReportExport.write(context,item,format)
                        temp=generated
                        promise.resolve(LocalReports.save(context,tree,generated,item,format))
                    }catch(e:Exception){promise.reject("SAVE_REPORT",e)}
                    finally{temp?.delete()}
                }
            }catch(e:Exception){promise.reject("SAVE_REPORT",e)}
        }}catch(e:Exception){promise.reject("CLOSED",e)}
    }
    @ReactMethod
    fun openSavedReport(uri:String,format:String,promise:Promise){
        main.post{
            try{
                val activity=currentActivity?:error("Open QTools first")
                activity.startActivity(LocalReports.openIntent(context,uri,format))
                promise.resolve("Opened")
            }catch(e:Exception){promise.reject("OPEN_REPORT",e)}
        }
    }
    @ReactMethod
    fun getQualityPreferences(promise:Promise){promise.resolve(uiPrefs.getString("quality","{}")?:"{}")}
    @ReactMethod
    fun saveQualityPreferences(raw:String,promise:Promise)=submitCheckpoint(promise){
        require(raw.length<=65536){"Preferences too large"}
        val input=JSONObject(raw)
        val format=input.optString("exportFormat","pdf")
        val destination=input.optString("exportDestination","save")
        require(format in setOf("pdf","png","csv","json")&&destination in setOf("save","share"))
        val clean=JSONObject().put("exportFormat",format).put("exportDestination",destination)
            .put("rememberExport",input.optBoolean("rememberExport",true))
            .put("individualCpu",input.optBoolean("individualCpu",false))
            .put("keepAwake",input.optBoolean("keepAwake",false))
            .put("recordingNotifications",input.optBoolean("recordingNotifications",true))
            .put("hiddenSeries",input.optJSONObject("hiddenSeries")?:JSONObject())
        check(uiPrefs.edit().putString("quality",clean.toString()).commit()){"Could not save preferences"}
        clean.toString()
    }
    @ReactMethod
    fun renameSession(id:String,name:String,promise:Promise)=submitCheckpoint(promise){
        historyStore.rename(id,name.trim().take(80))
        historyStore.detail(id)
    }


    // UI-only preferences: deliberately isolated from recording and overlay state.
    private val uiPrefs by lazy { context.getSharedPreferences("qtools_ui", android.content.Context.MODE_PRIVATE) }

    @ReactMethod
    fun getUiPreferences(promise: Promise) {
        promise.resolve(uiPrefs.getString("appearance", "{}") ?: "{}")
    }

    @ReactMethod
    fun saveUiPreferences(raw: String, promise: Promise) = submitCheckpoint(promise) {
        val input = JSONObject(raw)
        val mode = input.optString("mode", "AMOLED")
        val accent = input.optString("accent", "Monochrome")
        require(mode in setOf("AMOLED","Dark","Light","System") && accent in setOf("Monochrome","Ice","Mint","Violet","Amber","Rose"))
        val clean = JSONObject().put("mode",mode).put("accent",accent).put("haptics",input.optBoolean("haptics",true)).toString()
        check(uiPrefs.edit().putString("appearance",clean).commit()) { "Unable to save appearance" }
        clean
    }

    @ReactMethod
    fun uiHaptic() {
        main.post { currentActivity?.window?.decorView?.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
    }

    @ReactMethod
    fun launchApp(packageName: String, promise: Promise) {
        main.post {
            try {
                val activity = currentActivity ?: error("Open QTools first")
                val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: error("App is no longer launchable")
                activity.startActivity(intent)
                promise.resolve("Opened")
            } catch(error: Exception) { promise.reject("LAUNCH",error) }
        }
    }

    @ReactMethod
    fun appVersion(promise: Promise) {
        try { @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName,0)
            promise.resolve(info.versionName ?: "Unknown")
        } catch(error: Exception) { promise.reject("VERSION",error) }
    }


    private val metrics = DeviceMetrics(context)
    private val hardware = HardwareAccess(context,DeviceMetrics(context))
    private val metricsWorker = Executors.newSingleThreadScheduledExecutor()
    private val providerStatusWorker=Executors.newSingleThreadExecutor()
    private val providerStatusBusy=java.util.concurrent.atomic.AtomicBoolean(false)
    // Only the metrics worker touches this cache; Home reuses recent processor samples.
    private var processorSample:JSONObject?=null
    private fun readHardware(group:String):JSONObject=hardware.snapshot(group).also{if(group=="processor")processorSample=it}
    private val telemetry = SessionTelemetry()
    private var telemetryTask: ScheduledFuture<*>? = null
    private var metadataPackage=""
    // Metadata is captured at recording start, not inferred from the current app at report time.
    private fun recordingMetadata(pkg: String): JSONObject {
        val out=JSONObject().put("packageName",pkg).put("device",Build.MANUFACTURER+" "+Build.MODEL).put("android",Build.VERSION.RELEASE)
            .put("soc",if(Build.VERSION.SDK_INT>=31) Build.SOC_MODEL else Build.HARDWARE)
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
            telemetryTask?.cancel(false)
            val due=linkedMapOf("processor" to 500L,"battery" to 1000L,"memory" to 2000L,"storage" to 2000L,"network" to 2000L,"display" to 2000L)
            val last=mutableMapOf<String,Long>()
            telemetryTask=metricsWorker.scheduleWithFixedDelay({
                if(telemetry.currentId()!=id)return@scheduleWithFixedDelay
                for((group,period) in due){
                    if(telemetry.currentId()!=id)break
                    val now=SystemClock.elapsedRealtime()
                    if(now-(last[group]?:-10000L)<period)continue
                    last[group]=now
                    try {
                        val raw=readHardware(group)
                        if(group=="battery"){raw.optJSONObject("values")?.remove("cpuTemperature");raw.optJSONObject("values")?.remove("gpuTemperature")}
                        telemetry.sample(id,raw.optLong("sampledAt",SystemClock.elapsedRealtime()),raw)
                    } catch(_:Exception){telemetry.fail(id)}
                }
            },0,200,TimeUnit.MILLISECONDS)
        }
        val pkg=record.optString("packageName")
        if(telemetry.currentId()==id&&metadataPackage in setOf("","android")&&pkg.isNotBlank()&&pkg!="android"){metadataPackage=pkg;telemetry.updateMetadata(id,recordingMetadata(pkg))}
        telemetry.advance(id,record.optLong("recordingElapsedMs",0),terminal,JSONObject(checkpoint.current()).optString("foregroundPackage"))
        if(terminal){telemetryTask?.cancel(false);telemetryTask=null}
    }

    @ReactMethod
    fun hardwareDetails(group: String, promise: Promise) {
        try { metricsWorker.execute {
            try { promise.resolve(readHardware(group).toString()) }
            catch(error:Exception) { promise.reject("HARDWARE",error) }
        } } catch(error:Exception) { promise.reject("CLOSED",error) }
    }

    @ReactMethod
    fun deviceDiagnostics(promise: Promise) {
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

    @ReactMethod
    fun overlaySettings(promise: Promise) = submitCheckpoint(promise) {
        JSONObject(OverlaySettings.load(context).json()).put("permitted", Settings.canDrawOverlays(context)).toString()
    }

    @ReactMethod
    fun saveOverlaySettings(raw: String, promise: Promise) = submitCheckpoint(promise) {
        val config = OverlaySettings.parse(raw)
        OverlaySettings.save(context, config)
        JSONObject(config.json()).put("permitted", Settings.canDrawOverlays(context)).toString()
    }

    @ReactMethod
    fun requestOverlayPermission(promise: Promise) {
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

    @ReactMethod
    fun connectionStatus(promise: Promise) {
        try {
            val connected = try{Shizuku.pingBinder()}catch(_:Exception){false}
            val authorized=connected&&try{isAuthorized()}catch(_:Exception){false}
            promise.resolve(JSONObject().put("connected",connected)
                .put("authorized",authorized).put("provider",if(DaemonProvider.selected(context))"daemon" else "shizuku").toString())
        } catch (error: Exception) { promise.reject("SHIZUKU",error) }
    }

    @ReactMethod
    fun status(promise: Promise) {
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

    @ReactMethod
    fun authorize(promise: Promise) {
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

    @ReactMethod
    fun timeStats(packageName: String, promise: Promise) = withService(promise) {
        check(!checkpoint.isActive()) { "Stop monitoring before TimeStats diagnostics." }
        it.timeStats(packageName)
    }

    @ReactMethod
    fun layers(promise: Promise) = withService(promise) {
        check(!checkpoint.isActive()) { "Stop monitoring before listing layers." }
        val dump = it.layers()
        if (dump.length > 24000) dump.take(24000) + "\n[Output truncated]" else dump
    }

    @ReactMethod
    fun captureFrameTimes(packageName: String, promise: Promise) =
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

    @ReactMethod
    fun listLaunchableApps(promise: Promise) = submitCheckpoint(promise) {
        JSONArray(launchables().map {
            JSONObject().put("packageName", it.pkg).put("label", it.label).put("game", it.game)
        }).toString()
    }

    private fun includedGames(): Set<String> =
        context.getSharedPreferences("qtools_games", android.content.Context.MODE_PRIVATE)
            .getStringSet("extra_games", emptySet())?.toSet().orEmpty()

    @ReactMethod
    fun getIncludedGames(promise: Promise) = submitCheckpoint(promise) {
        JSONArray(includedGames().sorted()).toString()
    }

    @ReactMethod
    fun saveIncludedGames(raw: String, promise: Promise) = submitCheckpoint(promise) {
        check(!checkpoint.isActive()) { "Stop monitoring before changing included games." }
        val values = JSONArray(raw)
        val requested = (0 until values.length()).map { values.getString(it) }.toSet()
        val allowed = launchables().filter { !it.game }.map { it.pkg }.toSet()
        val next = requested.intersect(allowed)
        check(context.getSharedPreferences("qtools_games", android.content.Context.MODE_PRIVATE)
            .edit().putStringSet("extra_games", next).commit()) { "Could not save game library." }
        JSONArray(next.sorted()).toString()
    }

    @ReactMethod
    fun listHistory(offset: Int, promise: Promise) = submitCheckpoint(promise) { historyStore.list(offset) }

    @ReactMethod
    fun historyDetail(id: String, promise: Promise) = submitCheckpoint(promise) { historyStore.detail(id) }

    @ReactMethod
    fun exportSession(id:String,format:String,promise:Promise){
        try { worker.execute {
            try {
                val item=JSONObject(historyStore.detail(id))
                exportWorker.execute {
                    try {
                        val file=ReportExport.write(context,item,format)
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

    @ReactMethod
    fun saveSessionNote(id:String,note:String,promise:Promise)=submitCheckpoint(promise){
        historyStore.saveNote(id,note.take(2000))
        "Saved"
    }

    @ReactMethod
    fun deleteHistory(id: String, promise: Promise) = submitCheckpoint(promise) {
        historyStore.delete(id)
        "Deleted"
    }

    @ReactMethod
    fun appIcon(packageName: String, promise: Promise) {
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
        if (!terminal && id == lastRecordingId && now - lastRecordingWrite < 5000) return
        try {
            val status = if (interrupted && record.optBoolean("active")) "interrupted" else record.optString("historyStatus", "completed")
            // Empty explicitly requested recordings remain visible, with unavailable FPS.
            val copy = JSONObject(record.toString()).put("active", !terminal).put("historyStatus", status)
            telemetry.snapshot(id)?.let { copy.put("telemetry",it) }
            historyStore.saveRecording(copy, status)
            lastRecordingId = id; lastRecordingWrite = now
            if (terminal) {
                savedFinalId = id
                if(status=="completed")try{iconWorker.execute{CompletionNotice.post(context,copy)}}catch(_:Exception){}
            }
            historyError = null
        } catch (error: Exception) {
            historyError = "Session history: " + (error.message ?: error.javaClass.simpleName)
        }
    }

    private fun compactSnapshot(): String {
        val j = JSONObject(checkpoint.current())
        j.optJSONObject("recording")?.let { it.remove("points"); it.remove("frameTimes"); it.remove("appStats"); it.remove("frameStatistics") }
        return j.toString()
    }

    private fun persistCheckpoint(interrupted: Boolean = false) {
        persistRecording(JSONObject(checkpoint.current()).optJSONObject("recording"), interrupted)
    }

    private fun recordingCommand(minutes: Int): String {
        val remote = monitorRemote ?: error("Start FPS monitoring first")
        check(remoteReady(remote))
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
        OverlayRuntime.publish(overlayToken, compactSnapshot())
        return JSONObject(compactSnapshot()).put("historyError",historyError ?: JSONObject.NULL)
            .put("appCpuMs",appCpuMs() ?: JSONObject.NULL).toString()
    }

    @ReactMethod
    fun controlRecording(minutes: Int, promise: Promise) = submitCheckpoint(promise) { recordingCommand(minutes) }

    @ReactMethod
    fun startSystemMonitoring(promise: Promise) = withMonitorStart(promise) { remote ->
        check(Settings.canDrawOverlays(context)) { "Grant overlay permission first." }
        check(!checkpoint.isActive()) { "Stop the current monitor first." }
        persistCheckpoint()
        val last = JSONObject(checkpoint.current()).optJSONObject("recording")
        check(last == null || savedFinalId == last.optString("id")) { "Previous recording could not be saved. Free storage and retry." }
        val previous = OverlaySettings.load(context)
        val response = remote.startSystemMonitoring()
        try {
            OverlaySettings.save(context, previous.copy(enabled = true))
            beginCheckpoint(remote, response)
        } catch (error: Exception) {
            OverlaySettings.save(context, previous)
            try { remote.stopMonitoring() } catch (_: Exception) {}
            throw error
        }
    }

    @ReactMethod
    fun startAutoMonitoring(extraPackages: ReadableArray, promise: Promise) {
        val extras = (0 until extraPackages.size()).mapNotNull { extraPackages.getString(it) }.toSet()
        withMonitorStart(promise) { remote ->
            val apps = launchables()
            val games = apps.filter { it.game || it.pkg in extras }.map { it.pkg }.toTypedArray()
            beginCheckpoint(remote, remote.startAutoMonitoring(games))
        }
    }

    @ReactMethod
    fun startOverlayMonitoring(extraPackages: ReadableArray, promise: Promise) {
        val extras = (0 until extraPackages.size()).mapNotNull { extraPackages.getString(it) }.toSet()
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

    @ReactMethod
    fun startMonitoring(packageName: String, promise: Promise) =
        withMonitorStart(promise) { remote ->
            beginCheckpoint(remote, remote.startMonitoring(packageName.trim()))
        }

    private fun withMonitorStart(promise:Promise,call:(IQToolsService)->String)=withService(promise){remote->
        DaemonProvider.beginGame()
        try{call(remote)}finally{DaemonProvider.endGame()}
    }

    private fun beginCheckpoint(remote: IQToolsService, response: String): String {
        context.getSharedPreferences("qtools_overlay", android.content.Context.MODE_PRIVATE).edit().remove("last_error").apply()
        val started = checkpoint.record(response)
        appCpuStartMs = android.os.Process.getElapsedCpuTime()
        appCpuEndMs = null
        lastRecordingWrite = 0L
        lastRecordingId = ""
        checkpointTask?.cancel(false)
        monitorRemote = remote
        val token = OverlayRuntime.begin(started, { requestedToken ->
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
            context.startForegroundService(Intent(context, FpsOverlayService::class.java)
                .setAction(FpsOverlayService.ACTION_START).putExtra("token", token))
            checkpointTask = worker.scheduleWithFixedDelay({ refreshCheckpoint() }, 0, 500, TimeUnit.MILLISECONDS)
        } catch (error: Exception) {
            context.getSharedPreferences("qtools_overlay", android.content.Context.MODE_PRIVATE).edit()
                .putString("last_error", "Service launch: " + error.javaClass.simpleName + ": " + error.message).apply()
            stopSession()
            throw error
        }
        return started
    }

    @ReactMethod
    fun monitorSnapshot(promise: Promise) {
        submitCheckpoint(promise) {
            if (!checkpoint.isActive()) persistCheckpoint()
            JSONObject(compactSnapshot()).put("overlayError", context.getSharedPreferences("qtools_overlay", android.content.Context.MODE_PRIVATE).getString("last_error", null) ?: JSONObject.NULL)
                .put("historyError", historyError ?: JSONObject.NULL)
                .put("appCpuMs", appCpuMs() ?: JSONObject.NULL).toString()
        }
    }

    @ReactMethod
    fun stopMonitoring(promise: Promise) {
        submitCheckpoint(promise) { stopSession(); JSONObject(compactSnapshot()).put("historyError", historyError ?: JSONObject.NULL).put("appCpuMs", appCpuMs() ?: JSONObject.NULL).toString() }
    }

    private fun stopSession(): String {
        val remote = monitorRemote
        if (remote != null) {
            try {
                check(remoteReady(remote))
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

    private fun submitCheckpoint(promise: Promise, action: () -> String) {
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
            checkpoint.record(remote.monitorSnapshot())
            OverlayRuntime.publish(overlayToken, compactSnapshot())
            persistCheckpoint()
            if (!checkpoint.isActive()) endCheckpointPolling()
        } catch (_: Exception) {
            checkpoint.disconnect()
            persistCheckpoint(true)
            endCheckpointPolling()
        }
        return checkpoint.current()
    }

    private fun endCheckpointPolling() {
        if (appCpuStartMs > 0 && appCpuEndMs == null) appCpuEndMs = android.os.Process.getElapsedCpuTime()
        telemetryTask?.cancel(false);telemetryTask=null
        checkpointTask?.cancel(false)
        checkpointTask = null
        monitorRemote = null
        OverlayRuntime.clear(overlayToken)
        overlayToken = 0L
    }

    private fun isAuthorized() = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    private fun remoteReady(remote:IQToolsService)=remote is DaemonFpsProxy||(Shizuku.pingBinder()&&isAuthorized()&&remote.asBinder().isBinderAlive)
    // Status probes must not block FPS checkpoints or acquire a mutation gate.
    @ReactMethod fun selectedProviderStatus(promise:Promise){
        if(closed){promise.reject("CLOSED","QTools module closed");return}
        if(!providerStatusBusy.compareAndSet(false,true)){
            promise.reject("BUSY","Provider status check already in progress");return
        }
        try{providerStatusWorker.execute{
            var result:String?=null
            var failure:Exception?=null
            try{
                val daemon=DaemonProvider.selected(context)
                val connected=if(daemon)try{DaemonClient(context).status(2500);true}catch(_:Exception){false}
                    else try{Shizuku.pingBinder()}catch(_:Exception){false}
                val authorized=connected&&(daemon||try{isAuthorized()&&Shizuku.getUid()==2000}catch(_:Exception){false})
                check(!closed&&daemon==DaemonProvider.selected(context)){"Provider changed or module closed; refresh status"}
                result=JSONObject().put("provider",if(daemon)"daemon" else "shizuku").put("connected",connected)
                    .put("authorized",authorized).put("uid",if(authorized)2000 else JSONObject.NULL).toString()
            }catch(e:Exception){failure=e}
            finally{providerStatusBusy.set(false)}
            if(failure!=null)promise.reject("PROVIDER_STATUS",failure)else promise.resolve(result)
        }}catch(e:Exception){providerStatusBusy.set(false);promise.reject("PROVIDER_STATUS",e)}
    }
    @ReactMethod fun monitorConnectionStatus(promise:Promise)=submitCheckpoint(promise){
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
    @ReactMethod fun daemonStatus(promise:Promise)=submitCheckpoint(promise){
        val out=try{DaemonClient(context).status(2500).put("connected",true)}catch(_:java.io.FileNotFoundException){JSONObject().put("connected",false).put("error","No activation key yet")}catch(e:Exception){JSONObject().put("connected",false).put("error",(e.message?:e.javaClass.simpleName).take(200))}
        out.put("selected",DaemonProvider.selected(context)).put("activationBridge",activationBridgeState()).toString()
    }
    @ReactMethod fun selectDaemon(enabled:Boolean,promise:Promise)=submitCheckpoint(promise){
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
        DaemonProvider.beginGame()
        try{
            DaemonClient(context).call("stop")
            lastDaemonLaunch=Long.MIN_VALUE
            if(rotate)DaemonKey.clearAfterStop(context)
            return if(rotate)"Stop acknowledged; activation key cleared. Generate a new key when needed." else "Stop acknowledged. Refresh status to confirm."
        }finally{DaemonProvider.endGame()}
    }
    @ReactMethod fun stopDaemon(promise:Promise)=submitCheckpoint(promise){stopDaemonInternal(false)}
    @ReactMethod fun rotateDaemonKey(promise:Promise)=submitCheckpoint(promise){stopDaemonInternal(true)}
    @ReactMethod fun forceStopDaemons(consent:Boolean,promise:Promise)=submitCheckpoint(promise){
        check(consent){"Explicit force-stop consent required"}
        activationForeground()
        check(android.os.Process.myUid()/100000==0){"Only the Android owner profile is supported"}
        check(activationBridgeState()=="ready"){"Start and authorize Shizuku in ADB shell mode first"}
        DaemonProvider.beginGame()
        try{
            val service=activationAccess.get()
            activationForeground()
            // This is intentionally independent of the daemon protocol and key.
            val result=JSONObject(service.stopAllDaemons())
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
    private fun activationForeground(){
        check(!closed&&context.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED&&currentActivity!=null){"Open QTools in the foreground to activate"}
    }
    @ReactMethod fun startDaemon(promise:Promise)=submitCheckpoint(promise){
        activationForeground()
        check(android.os.Process.myUid()/100000==0){"Only the Android owner profile is supported"}
        check(android.os.Build.VERSION.SDK_INT>=26){"Daemon activation requires Android 8 or newer"}
        check(!checkpoint.isActive()&&monitorRemote==null){"Stop FPS monitoring before activating"}
        DaemonProvider.beginGame()
        try{
            val client=DaemonClient(context)
            // Idempotent start: never spawn a second daemon if the current one authenticates.
            val existing=try{client.status(2500)}catch(_:Exception){null}
            if(existing!=null){
                check(!existing.optBoolean("monitoring")){"The daemon already has a monitor session; wait for its lease to expire"}
                activationForeground()
                DaemonProvider.selectActivated(context)
                return@submitCheckpoint existing.put("connected",true).put("selected",true).put("activationBridge",activationBridgeState()).toString()
            }
            check(Shizuku.pingBinder()){"Start Shizuku first"}
            check(isAuthorized()){"Grant Shizuku access first"}
            check(Shizuku.getUid()==2000){"Shizuku must be started in ADB shell mode, not root mode"}
            val now=SystemClock.elapsedRealtime()
            check(lastDaemonLaunch==Long.MIN_VALUE||now-lastDaemonLaunch>=DaemonActivationPolicy.START_TIMEOUT_MS){"Previous activation is still settling; refresh status"}
            val service=activationAccess.get()
            activationForeground()
            val key=DaemonKey.getOrCreate(context)
            try{
                lastDaemonLaunch=SystemClock.elapsedRealtime()
                service.launch(key)
            }finally{key.fill(0)}
            val deadline=SystemClock.elapsedRealtime()+DaemonActivationPolicy.START_TIMEOUT_MS
            var verified:JSONObject?=null
            var lastFailure="No authenticated response"
            while(!closed&&SystemClock.elapsedRealtime()<deadline){
                val remaining=deadline-SystemClock.elapsedRealtime()
                if(remaining<=0)break
                verified=try{client.status(minOf(2500L,remaining))}catch(e:Exception){lastFailure=e.message?:e.javaClass.simpleName;null}
                if(verified!=null)break
                val sleep=(deadline-SystemClock.elapsedRealtime()).coerceIn(0L,DaemonActivationPolicy.START_RETRY_MS)
                if(sleep>0)Thread.sleep(sleep)
            }
            checkNotNull(verified){"Daemon startup failed: "+lastFailure.take(200)+". Refresh status or use Force stop all QTools daemons with Shizuku before retrying."}
            // Verify again after the Shizuku activation binding has been released.
            activationAccess.disconnectAndWait()
            Thread.sleep(DaemonActivationPolicy.START_RETRY_MS)
            val ready=try{client.status(2500)}catch(e:Exception){error("Daemon connection lost after activation service release: "+(e.message?:e.javaClass.simpleName))}
            check(!ready.optBoolean("monitoring")){"Daemon already has a monitor session"}
            activationForeground()
            DaemonProvider.selectActivated(context)
            ready.put("connected",true).put("selected",true).put("activationBridge",activationBridgeState()).toString()
        }finally{
            activationAccess.disconnect()
            DaemonProvider.endGame()
        }
    }

    private fun withService(promise: Promise, call: (IQToolsService) -> String) {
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
            }
        } } catch (error: Exception) { request.promise.reject("CLOSED",error) }
    }

    override fun invalidate() {
        main.post {
            closed = true
            applyAwake(false);awakeRequested=false
            folderRequest?.reject("CLOSED","QTools closed");folderRequest=null
            context.removeActivityEventListener(activityEvents)
            context.removeLifecycleEventListener(lifecycle)
            pending?.promise?.reject("CLOSED", "QTools module closed")
            pending = null
            service = null
            try { worker.execute {
                try { stopSession(); historyStore.close() } finally {
                    main.post { try { Shizuku.unbindUserService(args, connection, true) } catch (_: Exception) {} }
                }
            } } catch (_: Exception) {}
            activationAccess.close()
            hardware.close()
            providerStatusWorker.shutdownNow()
            metricsWorker.shutdownNow()
            iconWorker.shutdownNow()
            exportWorker.shutdownNow()
            worker.shutdown()
        }
        super.invalidate()
    }
}
