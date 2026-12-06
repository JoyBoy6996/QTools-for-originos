package com.qstats.originos

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import rikka.shizuku.Shizuku

class QStatsModule(context: ReactApplicationContext) : ReactContextBaseJavaModule(context) {
    private class ServiceRequest(val promise: Promise, val call: (IQStatsService) -> String)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor()
    // These fields belong to the worker thread, not the React Native UI.
    private val checkpoint = SessionCheckpoint()
    private var monitorRemote: IQStatsService? = null
    private var checkpointTask: ScheduledFuture<*>? = null
    private var service: IQStatsService? = null
    private var pending: ServiceRequest? = null
    private var closed = false
    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, QStatsService::class.java.name))
        .daemon(false)
        .processNameSuffix("qstats")
        .version(4)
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

    @ReactMethod
    fun startMonitoring(packageName: String, promise: Promise) =
        withService(promise) { remote ->
            val started = checkpoint.record(remote.startMonitoring(packageName.trim()))
            checkpointTask?.cancel(false)
            monitorRemote = remote
            checkpointTask = worker.scheduleWithFixedDelay({
                refreshCheckpoint()
            }, 0, 500, TimeUnit.MILLISECONDS)
            started
        }

    @ReactMethod
    fun monitorSnapshot(promise: Promise) {
        submitCheckpoint(promise) { refreshCheckpoint() }
    }

    @ReactMethod
    fun stopMonitoring(promise: Promise) {
        submitCheckpoint(promise) {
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
            checkpoint.current()
        }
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
            worker.shutdownNow()
        }
        super.invalidate()
    }
}
