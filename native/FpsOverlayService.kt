package com.qtools.originos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.Context
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.hardware.input.InputManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.util.Log
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class FpsOverlayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var windowContext: Context
    private var lastStartId = 0
    private var retryWindowAt = 0L
    private lateinit var notifications: NotificationManager
    private var widget: FpsView? = null
    private var params: WindowManager.LayoutParams? = null
    private var token = 0L
    private var stopping = false
    private var config = OverlaySettings()
    private var notificationKey = ""
    private var dragX = 0f
    private var dragY = 0f
    private var dragging = false
    private var moved = false
    private var choosing = false
    private var recordingLayout = false
    private var commandPendingUntil = 0L
    private val menuTimeout = Runnable {
        if (choosing && !stopping && OverlayRuntime.reading?.token == token && Settings.canDrawOverlays(this) &&
            OverlaySettings.load(this).let { it.enabled && !it.locked && it.opacity > 0 } &&
            (getSystemService(POWER_SERVICE) as PowerManager).isInteractive &&
            !(getSystemService(KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked) {
            choosing = false
            sendRecording(0)
            resizeWidget()
        } else { choosing = false; resizeWidget() }
    }
    private var startX = 0
    private var startY = 0
    private val prefs by lazy { getSharedPreferences("qtools_overlay", MODE_PRIVATE) }
    private val tick = object : Runnable {
        override fun run() {
            if (!stopping) {
                safeRender()
                if (!stopping) handler.postDelayed(this, 500)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // A Service has no attached Display. Create the window context lazily,
        // only when the user has granted permission and the overlay is needed.
        notifications = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "QTools monitoring", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val incoming = intent?.getLongExtra("token", 0L) ?: 0L
        if (intent?.action != ACTION_START) {
            if (incoming != token || token == 0L || OverlayRuntime.reading?.token != token) {
                if (token == 0L) stopSelf()
                return START_NOT_STICKY
            }
            when (intent?.action) {
                ACTION_STOP -> { terminate(true); return START_NOT_STICKY }
                ACTION_HIDE -> OverlaySettings.save(this, OverlaySettings.load(this).let { it.copy(enabled = !it.enabled) })
                ACTION_LOCK -> OverlaySettings.save(this, OverlaySettings.load(this).let { it.copy(locked = !it.locked) })
                ACTION_RECORD -> { cancelMenu(); sendRecording(if (isRecording()) -1 else 0); resizeWidget() }
            }
            safeRender()
            return START_NOT_STICKY
        }
        if (OverlayRuntime.reading?.token != incoming || incoming == 0L) {
            if (token == 0L) {
                // Fulfil startForegroundService's deadline even if start was cancelled before delivery.
                try { startForegroundCompat(notification("Session ended")) } catch (_: Exception) {}
                terminate(false)
            }
            return START_NOT_STICKY
        }
        cancelMenu()
        token = incoming
        commandPendingUntil = 0L
        stopping = false
        config = OverlaySettings.load(this)
        notificationKey = ""
        try {
            startForegroundCompat(notification("Monitoring armed"))
        } catch (error: Exception) {
            recordError("Foreground service startup", error)
            terminate(true)
            return START_NOT_STICKY
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, n)
    }

    private fun notification(status: String): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java)
        val open = PendingIntent.getActivity(this, 10, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(name: String, code: Int): PendingIntent = PendingIntent.getService(this, code,
            Intent(this, FpsOverlayService::class.java).setAction(name).putExtra("token", token),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("QTools • FPS monitor")
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, if (isRecording()) "Stop recording" else "Record manually", action(ACTION_RECORD, 14)).build())
            .addAction(Notification.Action.Builder(null, if (config.locked) "Interactive mode" else "Touch-through", action(ACTION_LOCK, 12)).build())
            .addAction(Notification.Action.Builder(null, "Stop monitor", action(ACTION_STOP, 13)).build())
            .build()
    }

    private fun recordError(stage: String, error: Exception) {
        Log.e("QToolsOverlay", stage, error)
        prefs.edit().putString("last_error", "$stage: ${error.javaClass.simpleName}: ${error.message ?: "No details"}").apply()
    }

    private fun safeRender() {
        try { render() }
        catch (error: Exception) {
            recordError("Overlay update", error)
            removeWidget()
            retryWindowAt = SystemClock.elapsedRealtime() + 2_000
        }
    }

    private fun ensureWindowContext() {
        if (::windowContext.isInitialized && ::wm.isInitialized) return
        val display = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: error("Primary display is unavailable")
        windowContext = if (Build.VERSION.SDK_INT >= 30)
            createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        else createDisplayContext(display)
        wm = windowContext.getSystemService(WINDOW_SERVICE) as WindowManager
    }

    private fun render() {
        val reading = OverlayRuntime.reading
        if (reading == null || reading.token != token || !OverlayRuntime.active(reading.json)) {
            terminate(false)
            return
        }
        val json = JSONObject(reading.json)
        val previous = config
        config = OverlaySettings.load(this)
        val state = json.optString("state")
        val target = json.optString("packageName").takeUnless { it == "null" || it.isBlank() }
        val foreground = json.optString("foregroundPackage").takeUnless { it == "null" || it.isBlank() }
        val permission = Settings.canDrawOverlays(this)
        val screenOn = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive &&
            !(getSystemService(KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        val sampleNs = json.optLong("sampledAtNs", 0L)
        val sampleAge = if (sampleNs > 0) (System.nanoTime() - sampleNs) / 1_000_000 else Long.MAX_VALUE
        val age = max(SystemClock.elapsedRealtime() - reading.receivedMs, sampleAge)
        val mode = OverlayPolicy.displayMode(config.enabled, permission, screenOn, state, target, foreground, age)
        val show = mode != OverlayPolicy.DisplayMode.HIDDEN
        val status = when {
            !permission && config.enabled -> "Overlay permission required • monitoring continues"
            age > 2000 -> "Waiting for fresh monitoring data"
            mode == OverlayPolicy.DisplayMode.LIVE -> "Monitoring " + (target ?: "app")
            show -> "Overlay ready • waiting for app data"
            else -> "Monitoring • " + state.replace('_', ' ')
        }
        val recording = json.optJSONObject("recording")
        val recordingActive = recording?.optBoolean("active") == true
        val layoutChanged = recordingLayout != recordingActive
        recordingLayout = recordingActive
        val key = status + config.enabled + config.locked + recordingActive
        if (notificationKey != key) {
            notifications.notify(ID, notification(if (recordingActive) "Recording • " + status else status))
            notificationKey = key
        }
        if (!show || config.opacity == 0) { cancelMenu(); removeWidget(); return }
        if (config.locked && choosing) cancelMenu()
        if (widget == null && SystemClock.elapsedRealtime() < retryWindowAt) return
        try {
            if (widget == null) createWidget()
            val view = widget ?: return
            val p = params ?: return
            if (previous != config || layoutChanged) {
                dragging = false
                sizeAndFlags(p)
                restorePosition(p)
                wm.updateViewLayout(view, p)
            }
            // Never carry previous game values or graph into the waiting overlay.
            view.update(if (mode == OverlayPolicy.DisplayMode.LIVE) json else JSONObject(), config, recording, choosing)
        } catch (error: Exception) {
            recordError("Overlay window", error)
            removeWidget()
            retryWindowAt = SystemClock.elapsedRealtime() + 2_000
            // Do not terminate measurement merely because OEM window policy rejects the overlay.
            try { notifications.notify(ID, notification("Overlay unavailable • monitoring continues")) } catch (_: Exception) {}
        }
    }

    private fun dp(value: Float): Int = (value * windowContext.resources.displayMetrics.density + 0.5f).toInt()

    private fun bounds(): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return Rect(metrics.bounds.left + insets.left, metrics.bounds.top + insets.top,
                metrics.bounds.right - insets.right, metrics.bounds.bottom - insets.bottom)
        }
        @Suppress("DEPRECATION")
        return Rect(0, 0, windowContext.resources.displayMetrics.widthPixels, windowContext.resources.displayMetrics.heightPixels)
    }

    private fun isRecording(): Boolean =
        OverlayRuntime.reading?.let { JSONObject(it.json).optJSONObject("recording")?.optBoolean("active") } == true

    private fun sendRecording(minutes: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now < commandPendingUntil) return
        commandPendingUntil = now + 750
        OverlayRuntime.requestRecording(token, minutes)
    }

    private fun cancelMenu() {
        handler.removeCallbacks(menuTimeout)
        choosing = false
    }

    private fun resizeWidget() {
        val v = widget ?: return
        val p = params ?: return
        try { sizeAndFlags(p); restorePosition(p); wm.updateViewLayout(v, p) }
        catch (error: Exception) { recordError("Overlay menu", error); removeWidget() }
        safeRender()
    }

    private fun tapWidget(x: Float, y: Float, v: FpsView) {
        if (SystemClock.elapsedRealtime() < commandPendingUntil) return
        if (choosing) {
            val baseWidth = 208f
            val baseHeight = 66f
            val scale = min(v.width / baseWidth, v.height / baseHeight)
            if (scale > 0 && y / scale >= 27f && y / scale <= 62f) {
                val localX = x / scale - 4f
                if (localX < 0 || localX >= 196f || localX % 50f > 46f) return
                val option = (localX / 50f).toInt()
                cancelMenu()
                sendRecording(listOf(5,10,15,20)[option])
                resizeWidget()
            }
        } else if (isRecording()) {
            sendRecording(-1)
        } else {
            choosing = true
            handler.removeCallbacks(menuTimeout)
            handler.postDelayed(menuTimeout,5000)
            resizeWidget()
        }
    }

    private fun sizeAndFlags(p: WindowManager.LayoutParams) {
        val scale = 0.75f + 0.75f * config.size / 100f
        val area = bounds()
        p.width = min(dp(if (choosing) 208f else (if (config.detailed) 184f else 104f) * scale), max(1, area.width()))
        p.height = min(dp(if (choosing) 66f else (if (config.detailed) 82f else 38f) * scale + (if (config.graph) 32f * scale else 0f) + (if (recordingLayout) 17f * scale else 0f)), max(1, area.height()))
        p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (config.locked) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)
        val maximum = if (Build.VERSION.SDK_INT >= 31) (getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch ?: 0.8f) else 1f
        p.alpha = OverlayPolicy.opacity(config.opacity / 100f, config.locked, maximum)
    }

    private fun restorePosition(p: WindowManager.LayoutParams) {
        val area = bounds()
        val orientation = if (windowContext.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"
        p.x = area.left + OverlayPolicy.position(prefs.getFloat(orientation + "x", 0.92f), area.width() - p.width)
        p.y = area.top + OverlayPolicy.position(prefs.getFloat(orientation + "y", 0.04f), area.height() - p.height)
    }

    private fun savePosition(p: WindowManager.LayoutParams) {
        val area = bounds()
        val orientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"
        prefs.edit().putFloat(orientation + "x", OverlayPolicy.fraction(p.x - area.left, area.width() - p.width))
            .putFloat(orientation + "y", OverlayPolicy.fraction(p.y - area.top, area.height() - p.height)).apply()
    }

    private fun createWidget() {
        ensureWindowContext()
        val v = FpsView()
        val p = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.LEFT
        p.setTitle("QTools FPS")
        sizeAndFlags(p)
        restorePosition(p)
        v.setOnTouchListener { _, event ->
            if (config.locked) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true; moved = false; dragX = event.rawX; dragY = event.rawY; startX = p.x; startY = p.y; true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener false
                    if (choosing) return@setOnTouchListener true
                    if (!moved && kotlin.math.hypot((event.rawX-dragX).toDouble(), (event.rawY-dragY).toDouble()) < android.view.ViewConfiguration.get(v.context).scaledTouchSlop) return@setOnTouchListener true
                    moved = true
                    val area = bounds()
                    p.x = (startX + (event.rawX - dragX).toInt()).coerceIn(area.left, max(area.left, area.right - p.width))
                    p.y = (startY + (event.rawY - dragY).toInt()).coerceIn(area.top, max(area.top, area.bottom - p.height))
                    try { wm.updateViewLayout(v, p) } catch (_: Exception) { removeWidget() }
                    true
                }
                MotionEvent.ACTION_UP -> { if (dragging) { dragging = false; if (moved) savePosition(p) else tapWidget(event.x,event.y,v) }; true }
                MotionEvent.ACTION_CANCEL -> { dragging = false; if (moved) savePosition(p); true }
                else -> true
            }
        }
        wm.addView(v, p)
        widget = v
        params = p
        prefs.edit().remove("last_error").apply()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Recreate to use the new usable display bounds and saved orientation-specific position.
        removeWidget()
        retryWindowAt = 0L
        if (!stopping) safeRender()
    }

    private fun removeWidget() {
        val v = widget
        widget = null; params = null; dragging = false
        if (v != null) try { wm.removeViewImmediate(v) } catch (_: Exception) {}
    }

    private fun terminate(stopMonitor: Boolean) {
        if (stopping) return
        stopping = true
        handler.removeCallbacks(tick)
        cancelMenu()
        removeWidget()
        if (stopMonitor) OverlayRuntime.requestStop(token)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStartId)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        cancelMenu()
        removeWidget()
        if (!stopping) OverlayRuntime.requestStop(token)
        stopping = true
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class FpsView : View(windowContext) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var fps = "√−1"
        private var average = "√−1"
        private var low = "√−1"
        private var frameTime = "√−1"
        private var graph = FloatArray(0)
        private var style = OverlaySettings()
        private var signature = ""
        private var menu = false
        private var recording = false
        private var recTime = ""
        fun update(j: JSONObject, settings: OverlaySettings, record: JSONObject?, choosingDuration: Boolean) {
            fun format(name: String): String {
                val number = j.optDouble(name, Double.NaN)
                return if (number.isFinite()) String.format(Locale.US, "%.1f", number) else "√−1"
            }
            val nextFps = format("fps")
            val nextAvg = format("average")
            val nextLow = format("low")
            val frame = j.optDouble("fps", Double.NaN)
            val nextTime = if (frame.isFinite() && frame > 0) String.format(Locale.US, "%.2f", 1000 / frame) else "√−1"
            val array = j.optJSONArray("frameTimes")
            val nextGraph = if (settings.graph && array != null) FloatArray(min(60, array.length())) {
                array.optDouble(array.length() - min(60, array.length()) + it, 0.0).toFloat()
            } else FloatArray(0)
            val active = record?.optBoolean("active") == true
            val seconds = (record?.optLong("recordingElapsedMs") ?: 0L) / 1000
            val time = String.format(Locale.US,"%d:%02d",seconds/60,seconds%60)
            val nextSignature = listOf(nextFps, nextAvg, nextLow, nextTime, settings, nextGraph.contentHashCode(), active, time, choosingDuration).joinToString("|")
            if (signature == nextSignature) return
            signature = nextSignature
            menu = choosingDuration; recording = active; recTime = time
            fps = nextFps; average = nextAvg; low = nextLow; frameTime = nextTime; graph = nextGraph; style = settings
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat(); val h = height.toFloat()
            val baseW = if (menu) 208f else if (style.detailed) 184f else 104f
            val contentH = (if (style.detailed) 82f else 38f) + if (style.graph) 32f else 0f
            val baseH = if (menu) 66f else contentH + if (recording) 17f else 0f
            val scale = min(w / baseW, h / baseH)
            canvas.save()
            canvas.scale(scale, scale)
            paint.color = Color.rgb(15, 20, 27); paint.style = Paint.Style.FILL
            canvas.drawRoundRect(0f, 0f, baseW, baseH, 8f, 8f, paint)
            val accent = when (style.color) {
                "white" -> Color.WHITE
                "amber" -> 0xffffd166.toInt()
                "cyan" -> 0xff67e8f9.toInt()
                else -> 0xffa9e8ce.toInt()
            }
            fun text(s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
                paint.color = color; paint.textSize = size
                paint.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
                canvas.drawText(s, x, y, paint)
            }
            if (menu) {
                text("Record FPS • choose minutes", 8f, 17f, 11f, accent, true)
                for ((i, duration) in listOf(5,10,15,20).withIndex()) {
                    val x = 4f + i * 50f
                    paint.color = Color.rgb(38,54,68)
                    canvas.drawRoundRect(x,26f,x+46f,62f,5f,5f,paint)
                    text(duration.toString(),x+12f,48f,14f,Color.WHITE,true)
                }
                canvas.restore()
                return
            }
            text(fps, 9f, 27f, 23f, accent, true)
            text("FPS", if (style.detailed) 100f else 77f, 26f, 10f, accent)
            if (style.detailed) {
                text("AVG " + average, 9f, 47f, 12f, Color.WHITE)
                text("1% " + low, 96f, 47f, 12f, Color.WHITE)
                text("Frame interval " + frameTime + " ms", 9f, 66f, 11f, 0xffc4ceda.toInt())
            }
            if (style.graph && graph.isNotEmpty()) {
                paint.color = accent
                val graphTop = contentH - 28f
                val stride = (baseW - 18f) / graph.size
                for (i in graph.indices) {
                    val bar = graph[i].coerceIn(0f, 80f) / 80f * 23f
                    val x = 9f + i * stride
                    canvas.drawRect(x, graphTop + 24f - max(1f, bar), x + max(0.5f, stride - 0.6f), graphTop + 24f, paint)
                }
            }
            if (recording) {
                paint.color = 0xffff6969.toInt(); canvas.drawCircle(10f,contentH + 7f,2.7f,paint)
                text("REC " + recTime, 17f, contentH + 11f, 10f, 0xffff6969.toInt(), true)
            } else if (!style.locked) text("••", baseW - 19f, 11f, 10f, accent)
            canvas.restore()
        }
    }

    companion object {
        private const val CHANNEL = "qtools_monitor"
        private const val ID = 4120
        const val ACTION_START = "com.qtools.originos.START_MONITOR"
        private const val ACTION_STOP = "com.qtools.originos.STOP_MONITOR"
        private const val ACTION_HIDE = "com.qtools.originos.TOGGLE_OVERLAY"
        private const val ACTION_RECORD = "com.qtools.originos.TOGGLE_RECORDING"
        private const val ACTION_LOCK = "com.qtools.originos.TOGGLE_LOCK"
    }
}
