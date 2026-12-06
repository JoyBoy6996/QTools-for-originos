package com.qstats.originos

import android.content.ComponentName
import android.content.Intent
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
    // These fields belong to the worker thread, not the React Native UI.
    private val checkpoint = SessionCheckpoint()
    private var overlayToken = 0L
    private var monitorRemote: IQStatsService? = null
    private var checkpointTask: ScheduledFuture<*>? = null
    private var service: IQStatsService? = null
    private var pending: ServiceRequest? = null
    private var closed = false
    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, QStatsService::class.java.name))
        .daemon(false)
        .processNameSuffix("qstats")
        .version(7)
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
        checkpointTask?.cancel(false)
        monitorRemote = remote
        val token = OverlayRuntime.begin(started) { requestedToken ->
            try { worker.execute { if (overlayToken == requestedToken) stopSession() } }
            catch (_: Exception) {}
        }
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
            JSONObject(refreshCheckpoint()).put("overlayError", context.getSharedPreferences("qstats_overlay", android.content.Context.MODE_PRIVATE).getString("last_error", null) ?: JSONObject.NULL).toString()
        }
    }

    @ReactMethod
    fun stopMonitoring(promise: Promise) {
        submitCheckpoint(promise) { stopSession() }
    }

    private fun stopSession(): String {
        val remote = monitorRemote
        if (remote != null) {
            try {
                check(Shizuku.pingBinder() && isAuthorized() && remote.asBinder().isBinderAlive)
                checkpoint.record(remote.stopMonitoring())
            } catch (_: Exception) {
                checkpoint.disconnect()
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
            if (!checkpoint.isActive()) endCheckpointPolling()
        } catch (_: Exception) {
            checkpoint.disconnect()
            endCheckpointPolling()
        }
        return checkpoint.current()
    }

    private fun endCheckpointPolling() {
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
            try {
                Shizuku.unbindUserService(args, connection, true)
            } catch (_: Exception) {
                // Shizuku may already be disconnected.
            }
            try { worker.execute { stopSession() } } catch (_: Exception) {}
            worker.shutdown()
        }
        super.invalidate()
    }
}
