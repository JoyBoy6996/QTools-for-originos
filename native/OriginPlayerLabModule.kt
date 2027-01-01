package com.qtools.originos

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Local, opt-in diagnostics only. No playback, callback injection or settings writes. */
class OriginPlayerLabModule(private val react: ReactApplicationContext) :
    ReactContextBaseJavaModule(react) {
    private val app = react.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "QTools-OriginPlayerLab").apply { isDaemon = true }
    }
    private val workerBusy = AtomicBoolean(false)
    @Volatile private var invalid = false
    private var active: Probe? = null

    override fun getName() = "QToolsOriginPlayerLab"

    private inner class Probe(val promise: Promise) : ServiceConnection {
        val values = linkedMapOf<String, String>()
        var bound = false
        var started = false
        val cancelled = AtomicBoolean(false)
        val timeout = Runnable { finish(this, "timeout", "No response within 20 seconds; the connection was released.") }
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (active !== this || started) return
            started = true
            values["binding"] = "Connected"
            submit(this, { inspectBinder(binder, cancelled) }) { result ->
                result.fold(
                    onSuccess = { fields ->
                        values.putAll(fields)
                        val readable = fields["activePackage"] != null
                        val partial = fields.containsKey("optionalErrors")
                        finish(this, if (!readable) "failed" else if (partial) "partial" else "complete",
                            if (!readable) "The service did not return a package." else if (partial) "Package read succeeded; some optional reads failed." else "Read-only Binder test finished.")
                    },
                    onFailure = { finish(this, "failed", describe(it)) }
                )
            }
        }
        override fun onServiceDisconnected(name: ComponentName) = finish(this, "disconnected", "Origin Player disconnected.")
        override fun onBindingDied(name: ComponentName) = finish(this, "disconnected", "Origin Player binding died.")
        override fun onNullBinding(name: ComponentName) = finish(this, "failed", "Origin Player returned no Binder.")
    }

    @ReactMethod
    fun inspect(promise: Promise) {
        main.post {
            if (invalid) { promise.reject("LAB_UNAVAILABLE", "Lab module unavailable."); return@post }
            if (active != null || workerBusy.get()) {
                promise.reject("LAB_BUSY", "A previous Binder read is still finishing."); return@post
            }
            val probe = Probe(promise)
            active = probe
            main.postDelayed(probe.timeout, TIMEOUT_MS)
            submit(probe, { verifyPackage(probe.cancelled) }) { result ->
                result.fold(
                    onSuccess = { fields ->
                        probe.values.putAll(fields)
                        if (fields["compatibility"] != "Exact APK match") {
                            finish(probe, "unsupported", "This APK has not been audited; no Binder transaction was attempted.")
                        } else {
                            try {
                                val intent = Intent().setComponent(ComponentName(PACKAGE, SERVICE))
                                // Do not start the service if it is not already available.
                                probe.bound = app.bindService(intent, probe, 0)
                                if (!probe.bound) finish(probe, "failed", "Binding not accepted. Play music and show Origin Player first.")
                            } catch (e: Exception) {
                                finish(probe, "failed", describe(e))
                            }
                        }
                    },
                    onFailure = { finish(probe, "failed", describe(it)) }
                )
            }
        }
    }

    @ReactMethod
    fun cancel() {
        main.post { active?.let { finish(it, "cancelled", "Test cancelled.") } }
    }

    override fun invalidate() {
        invalid = true
        main.post {
            active?.let { finish(it, "cancelled", "Lab closed.") }
            worker.shutdownNow()
        }
        super.invalidate()
    }

    private fun <T> submit(probe: Probe, task: () -> T, complete: (Result<T>) -> Unit) {
        if (!workerBusy.compareAndSet(false, true)) {
            finish(probe, "failed", "A previous Binder read is still finishing.")
            return
        }
        try {
            worker.execute {
                val result = runCatching(task)
                workerBusy.set(false)
                main.post { if (active === probe && !invalid) complete(result) }
            }
        } catch (e: Exception) {
            workerBusy.set(false)
            finish(probe, "failed", describe(e))
        }
    }

    private fun finish(probe: Probe, status: String, detail: String) {
        if (active !== probe) return
        active = null
        probe.cancelled.set(true)
        main.removeCallbacks(probe.timeout)
        if (probe.bound) {
            probe.bound = false
            try { app.unbindService(probe) } catch (_: Exception) { }
        }
        val map = Arguments.createMap()
        map.putString("status", status)
        map.putString("detail", detail)
        for ((key, value) in probe.values) map.putString(key, value)
        probe.promise.resolve(map)
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(cancelled: AtomicBoolean): Map<String, String> {
        val pm = app.packageManager
        val info = pm.getPackageInfo(PACKAGE, 0)
        val application = info.applicationInfo ?: error("Origin Player application info unavailable.")
        val service = pm.getServiceInfo(ComponentName(PACKAGE, SERVICE), 0)
        val fields = linkedMapOf("version" to (info.versionName ?: "Unknown"))
        if ((application.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
            !service.exported || !service.enabled || !application.enabled ||
            info.versionName != AUDITED_VERSION || !application.splitSourceDirs.isNullOrEmpty()) {
            fields["compatibility"] = "Unsupported package or service"
            return fields
        }
        val digest = MessageDigest.getInstance("SHA-256")
        File(application.sourceDir).inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if (cancelled.get() || Thread.currentThread().isInterrupted) error("Test cancelled.")
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        fields["apkSha256"] = sha
        fields["compatibility"] = if (sha == AUDITED_SHA256) "Exact APK match" else "APK hash differs"
        return fields
    }

    private fun inspectBinder(binder: IBinder, cancelled: AtomicBoolean): Map<String, String> {
        check(binder.interfaceDescriptor == DESCRIPTOR) { "Unexpected Binder descriptor; no transaction attempted." }
        val fields = linkedMapOf("descriptor" to DESCRIPTOR)
        check(!cancelled.get()) { "Test cancelled." }
        val pkg = readString(binder, TX_PACKAGE)
        if (pkg.isNullOrBlank()) return fields
        fields["activePackage"] = pkg.take(255)
        val errors = mutableListOf<String>()
        fun optional(label: String, read: () -> String) {
            if (cancelled.get()) return
            try { fields[label] = read() } catch (e: Exception) { errors.add("$label: ${describe(e)}") }
        }
        optional("artwork") {
            val path = readString(binder, TX_ALBUM)
            when {
                path.isNullOrBlank() -> "Not available"
                path.startsWith("content:") -> {
                    inspectArtwork(Uri.parse(path), pkg, cancelled, fields)
                    "Content URI available"
                }
                path.startsWith("http:") || path.startsWith("https:") -> "Network URI available (not fetched)"
                else -> "Local artwork reference available (not opened)"
            }
        }
        optional("playState") { readMetric(binder, Metric.STATE) }
        optional("position") { readMetric(binder, Metric.POSITION) }
        optional("duration") { readMetric(binder, Metric.DURATION) }
        optional("bigCover") { readGlobalFlag("is_big_cover") }
        optional("immersiveCover") { readGlobalFlag("is_big_cover_card_immersive") }
        optional("mediaMetadata") { inspectMediaMetadata(pkg) }
        optional("sourceConsistency") {
            if (readString(binder, TX_PACKAGE) == pkg) "Same package at start and end"
            else "Source changed during test; repeat for a reliable comparison"
        }
        if (errors.isNotEmpty()) fields["optionalErrors"] = errors.joinToString("\n")
        return fields
    }

    // Only inspecting the header of a service-returned content URI. Never export its path,
    // open a network/file URI, grant permissions, or allocate a decoded artwork bitmap.
    private fun inspectArtwork(uri: Uri, pkg: String, cancelled: AtomicBoolean, fields: MutableMap<String, String>) {
        val authority = uri.authority
        if (uri.scheme != "content" || authority.isNullOrBlank() || authority.contains('@')) {
            fields["artworkAccess"] = "Unsupported content authority"
            return
        }
        fields["artworkAuthority"] = authority.take(255)
        try {
            val provider = app.packageManager.resolveContentProvider(authority, 0)
            if (provider == null) {
                fields["artworkAccess"] = "Provider not visible"
                return
            }
            fields["artworkProvider"] = provider.packageName
            val allowed = provider.packageName == PACKAGE || provider.packageName == pkg
            if (!allowed) {
                fields["artworkAccess"] = "Unrelated provider; not opened"
                return
            }
            if (cancelled.get()) return
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val input = app.contentResolver.openInputStream(uri)
            if (input == null) {
                fields["artworkAccess"] = "Provider returned no stream"
                return
            }
            input.use { stream ->
                BitmapFactory.decodeStream(HeaderStream(stream, cancelled), null, options)
            }
            fields["artworkAccess"] = "Readable"
            if (options.outWidth > 0 && options.outHeight > 0) {
                fields["artworkDimensions"] = "${options.outWidth} × ${options.outHeight} px"
                fields["artworkMime"] = options.outMimeType ?: "Unknown"
            } else {
                fields["artworkDimensions"] = "Header not recognized within read limit"
            }
        } catch (e: SecurityException) {
            fields["artworkAccess"] = "Permission denied by provider"
        } catch (e: Exception) {
            fields["artworkAccess"] = "Read unavailable (${e.javaClass.simpleName})"
        }
    }

    // Limit header reads, including skip(), so corrupt/large images are not fully consumed.
    // A blocked Binder or provider call may still outlive the screen's timeout.
    private class HeaderStream(input: InputStream, private val cancelled: AtomicBoolean) : FilterInputStream(input) {
        private var remaining = 2L * 1024 * 1024
        private fun availableBudget() = if (cancelled.get() || Thread.currentThread().isInterrupted) 0L else remaining
        override fun read(): Int {
            if (availableBudget() == 0L) return -1
            val value = `in`.read()
            if (value >= 0) remaining--
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val limit = minOf(length.toLong(), availableBudget()).toInt()
            if (limit == 0) return -1
            val count = `in`.read(buffer, offset, limit)
            if (count > 0) remaining -= count.toLong()
            return count
        }
        override fun skip(count: Long): Long {
            val amount = minOf(count.coerceAtLeast(0L), availableBudget())
            if (amount == 0L) return 0L
            val skipped = `in`.skip(amount)
            remaining -= skipped
            return skipped
        }
        override fun available(): Int = minOf(`in`.available().toLong(), availableBudget()).toInt()
        override fun markSupported() = false
    }

    private fun readGlobalFlag(name: String): String {
        return try {
            when (Settings.Global.getString(app.contentResolver, name)) {
                "1" -> "1 (enabled)"
                "0" -> "0 (disabled)"
                null -> "Not set or unavailable"
                else -> "Other value"
            }
        } catch (_: SecurityException) { "Not readable" }
    }

    @Suppress("DEPRECATION")
    private fun inspectMediaMetadata(pkg: String): String {
        // No new permissions or notification-listener access is requested by the lab.
        if (app.checkSelfPermission("android.permission.MEDIA_CONTENT_CONTROL") != PackageManager.PERMISSION_GRANTED) {
            return "Unavailable (Android has not granted media session access)"
        }
        val manager = app.getSystemService(MediaSessionManager::class.java) ?: return "Service unavailable"
        val sessions = manager.getActiveSessions(null).filter { it.packageName == pkg }
        val session = sessions.firstOrNull { it.playbackState?.state == 3 } ?: sessions.firstOrNull()
            ?: return "No matching session"
        val metadata = session.metadata ?: return "No metadata"
        val lines = mutableListOf<String>()
        for ((label, key) in listOf(
            "Title" to MediaMetadata.METADATA_KEY_TITLE,
            "Artist" to MediaMetadata.METADATA_KEY_ARTIST,
            "Album" to MediaMetadata.METADATA_KEY_ALBUM,
            "ART_URI" to MediaMetadata.METADATA_KEY_ART_URI,
            "ALBUM_ART_URI" to MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
            "DISPLAY_ICON_URI" to MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
        )) lines.add("$label: " + if (metadata.getString(key).isNullOrBlank()) "absent" else "present")
        for ((label, key) in listOf(
            "ART" to MediaMetadata.METADATA_KEY_ART,
            "ALBUM_ART" to MediaMetadata.METADATA_KEY_ALBUM_ART,
            "DISPLAY_ICON" to MediaMetadata.METADATA_KEY_DISPLAY_ICON
        )) {
            val bitmap = metadata.getBitmap(key)
            lines.add("$label: " + if (bitmap == null) "absent" else "${bitmap.width} × ${bitmap.height} px")
        }
        return lines.joinToString("\n")
    }

    private fun readString(binder: IBinder, code: Int): String? {
        require(code == TX_PACKAGE || code == TX_ALBUM)
        val request = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            request.writeInterfaceToken(DESCRIPTOR)
            check(binder.transact(code, request, reply, 0)) { "Read-only transaction not supported." }
            reply.readException()
            return reply.readString()
        } finally { reply.recycle(); request.recycle() }
    }

    private enum class Metric(val action: String) {
        STATE("get_play_state"), POSITION("get_position"), DURATION("get_duration")
    }

    private fun readMetric(binder: IBinder, metric: Metric): String {
        val request = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            request.writeInterfaceToken(DESCRIPTOR)
            request.writeString(metric.action)
            // Audited AIDL nullable Bundle encoding: presence marker, then Bundle.
            request.writeInt(1)
            Bundle().writeToParcel(request, 0)
            check(binder.transact(TX_EXECUTE, request, reply, 0)) { "Read-only query not supported." }
            reply.readException()
            if (reply.readInt() == 0) return "Not available"
            val result = Bundle.CREATOR.createFromParcel(reply)
            @Suppress("DEPRECATION")
            val value = result.get("returnData")
            val code = result.getInt("returnCode", -1)
            check(code == 0 || value is Number || value is Boolean) { "Service returned code $code." }
            return when (value) {
                is Number, is Boolean -> value.toString()
                else -> "Not available (code $code)"
            }
        } finally { reply.recycle(); request.recycle() }
    }

    private fun describe(error: Throwable): String = (error.javaClass.simpleName + ": " +
        (error.message ?: "No details")).take(500)

    companion object {
        private const val PACKAGE = "com.vivo.musicwidgetmix"
        private const val SERVICE = "$PACKAGE.service.MusicWidgetMixService"
        private const val DESCRIPTOR = "$PACKAGE.IMusicWidgetMixService"
        private const val AUDITED_VERSION = "17.0.12.0"
        private const val AUDITED_SHA256 = "135ccf4f43f85dc2621f1d2d18779a081c646364028ac2ea9477ae0e13dd461f"
        private const val TIMEOUT_MS = 20_000L
        private const val TX_PACKAGE = 3
        private const val TX_ALBUM = 16
        private const val TX_EXECUTE = 50
    }
}
