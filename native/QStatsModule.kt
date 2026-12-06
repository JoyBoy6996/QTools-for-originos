package com.qstats.originos

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.util.UUID
import android.provider.Settings
import android.net.Uri
import android.content.pm.ApplicationInfo
import android.os.Build
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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

class QStatsModule(private val context: ReactApplicationContext) : ReactContextBaseJavaModule(context) {
    private class ServiceRequest(val promise: Promise, val call: (IQStatsService) -> String)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val iconWorker = Executors.newSingleThreadExecutor()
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
    private var monitorRemote: IQStatsService? = null
    private var checkpointTask: ScheduledFuture<*>? = null
    private var service: IQStatsService? = null
    private var pending: ServiceRequest? = null
    private var closed = false
    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, QStatsService::class.java.name))
        .daemon(false)
        .processNameSuffix("qstats")
        .version(11)
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (closed) return
            val remote = IQStatsService.Stub.asInterface(binder)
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

    override fun getName() = "QStats"

    @ReactMethod
    fun deviceDiagnostics(promise: Promise) {
        main.post {
            try {
                val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val manager = context.getSystemService(android.os.BatteryManager::class.java)
                val temp = battery?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                val current = manager?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                val level = manager?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val power = context.getSystemService(android.os.PowerManager::class.java)
                val display = context.getSystemService(android.hardware.display.DisplayManager::class.java)?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
                promise.resolve(JSONObject()
                    .put("batteryC", temp?.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 } ?: JSONObject.NULL)
                    .put("batteryMa", current?.takeIf { it != Int.MIN_VALUE }?.let { it / 1000.0 } ?: JSONObject.NULL)
                    .put("batteryPercent", level?.takeIf { it in 0..100 } ?: JSONObject.NULL)
                    .put("thermalStatus", if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus ?: JSONObject.NULL else JSONObject.NULL)
                    .put("dashboardDisplayHz", display?.refreshRate?.toDouble() ?: JSONObject.NULL)
                    .toString())
            } catch (error: Exception) { promise.reject("DEVICE_DIAGNOSTICS", error) }
        }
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
                    val activity = currentActivity ?: error("Open QStats first")
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                }
                promise.resolve("Grant display over other apps, then return to QStats.")
            } catch (error: Exception) { promise.reject("OVERLAY_PERMISSION", error) }
        }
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
    fun layers(promise: Promise) = withService(promise) { it.layers() }

    @ReactMethod
    fun captureFrameTimes(packageName: String, promise: Promise) =
        withService(promise) { it.captureFrameTimes(packageName.trim()) }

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
        context.getSharedPreferences("qstats_games", android.content.Context.MODE_PRIVATE)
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
        check(context.getSharedPreferences("qstats_games", android.content.Context.MODE_PRIVATE)
            .edit().putStringSet("extra_games", next).commit()) { "Could not save game library." }
        JSONArray(next.sorted()).toString()
    }

    @ReactMethod
    fun listHistory(offset: Int, promise: Promise) = submitCheckpoint(promise) { historyStore.list(offset) }

    @ReactMethod
    fun historyDetail(id: String, promise: Promise) = submitCheckpoint(promise) { historyStore.detail(id) }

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
        val now = SystemClock.elapsedRealtime()
        if (!terminal && id == lastRecordingId && now - lastRecordingWrite < 5000) return
        try {
            val status = if (interrupted && record.optBoolean("active")) "interrupted" else record.optString("historyStatus", "completed")
            // Empty explicitly requested recordings remain visible, with unavailable FPS.
            val copy = JSONObject(record.toString()).put("active", !terminal).put("historyStatus", status)
            historyStore.saveRecording(copy, status)
            lastRecordingId = id; lastRecordingWrite = now
            if (terminal) savedFinalId = id
            historyError = null
        } catch (error: Exception) {
            historyError = "Session history: " + (error.message ?: error.javaClass.simpleName)
        }
    }

    private fun persistCheckpoint(interrupted: Boolean = false) {
        persistRecording(JSONObject(checkpoint.current()).optJSONObject("recording"), interrupted)
    }

    private fun recordingCommand(minutes: Int): String {
        val remote = monitorRemote ?: error("Start FPS monitoring first")
        check(Shizuku.pingBinder() && isAuthorized() && remote.asBinder().isBinderAlive)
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
        OverlayRuntime.publish(overlayToken, checkpoint.current())
        return checkpoint.current()
    }

    @ReactMethod
    fun controlRecording(minutes: Int, promise: Promise) = submitCheckpoint(promise) { recordingCommand(minutes) }

    @ReactMethod
    fun startSystemMonitoring(promise: Promise) = withService(promise) { remote ->
        check(Settings.canDrawOverlays(context)) { "Grant overlay permission first." }
        check(!checkpoint.isActive()) { "Stop the current monitor first." }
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
        withService(promise) { remote ->
            val apps = launchables()
            val games = apps.filter { it.game || it.pkg in extras }.map { it.pkg }.toTypedArray()
            beginCheckpoint(remote, remote.startAutoMonitoring(games))
        }
    }

    @ReactMethod
    fun startOverlayMonitoring(extraPackages: ReadableArray, promise: Promise) {
        val extras = (0 until extraPackages.size()).mapNotNull { extraPackages.getString(it) }.toSet()
        withService(promise) { remote ->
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
        withService(promise) { remote ->
            beginCheckpoint(remote, remote.startMonitoring(packageName.trim()))
        }

    private fun beginCheckpoint(remote: IQStatsService, response: String): String {
        context.getSharedPreferences("qstats_overlay", android.content.Context.MODE_PRIVATE).edit().remove("last_error").apply()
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
            context.getSharedPreferences("qstats_overlay", android.content.Context.MODE_PRIVATE).edit()
                .putString("last_error", "Service launch: " + error.javaClass.simpleName + ": " + error.message).apply()
            stopSession()
            throw error
        }
        return started
    }

    @ReactMethod
    fun monitorSnapshot(promise: Promise) {
        submitCheckpoint(promise) {
            JSONObject(checkpoint.current()).put("overlayError", context.getSharedPreferences("qstats_overlay", android.content.Context.MODE_PRIVATE).getString("last_error", null) ?: JSONObject.NULL)
                .put("historyError", historyError ?: JSONObject.NULL)
                .put("appCpuMs", appCpuMs() ?: JSONObject.NULL).toString()
        }
    }

    @ReactMethod
    fun stopMonitoring(promise: Promise) {
        submitCheckpoint(promise) { JSONObject(stopSession()).put("historyError", historyError ?: JSONObject.NULL).put("appCpuMs", appCpuMs() ?: JSONObject.NULL).toString() }
    }

    private fun stopSession(): String {
        val remote = monitorRemote
        if (remote != null) {
            try {
                check(Shizuku.pingBinder() && isAuthorized() && remote.asBinder().isBinderAlive)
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
            check(Shizuku.pingBinder() && isAuthorized() && remote.asBinder().isBinderAlive)
            checkpoint.record(remote.monitorSnapshot())
            OverlayRuntime.publish(overlayToken, checkpoint.current())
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
        checkpointTask?.cancel(false)
        checkpointTask = null
        monitorRemote = null
        OverlayRuntime.clear(overlayToken)
        overlayToken = 0L
    }

    private fun isAuthorized() = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    private fun withService(promise: Promise, call: (IQStatsService) -> String) {
        main.post {
            if (closed) {
                promise.reject("CLOSED", "QStats module closed")
                return@post
            }
            if (pending != null) {
                promise.reject("BUSY", "Shizuku service connection pending")
                return@post
            }
            try {
                check(Shizuku.pingBinder() && isAuthorized()) { "Start Shizuku and grant permission first" }
                val request = ServiceRequest(promise, call)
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

    private fun dispatch(remote: IQStatsService, request: ServiceRequest) {
        worker.execute {
            try {
                request.promise.resolve(request.call(remote))
            } catch (error: Exception) {
                request.promise.reject("DUMP_FAILED", error)
            }
        }
    }

    override fun invalidate() {
        main.post {
            closed = true
            pending?.promise?.reject("CLOSED", "QStats module closed")
            pending = null
            service = null
            try { worker.execute {
                try { stopSession(); historyStore.close() } finally {
                    main.post { try { Shizuku.unbindUserService(args, connection, true) } catch (_: Exception) {} }
                }
            } } catch (_: Exception) {}
            iconWorker.shutdownNow()
            worker.shutdown()
        }
        super.invalidate()
    }
}
