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
    private var recovering = false
    private var config = OverlaySettings()
    private var notificationKey = ""
    private var configRaw:String?=null
    private var cachedConfig=OverlaySettings()
    private fun readConfig():OverlaySettings{
        val raw=prefs.getString("settings","{}")?:"{}"
        if(configRaw!=raw){cachedConfig=try{OverlaySettings.parse(raw)}catch(_:Exception){OverlaySettings()};configRaw=raw}
        return cachedConfig
    }
    private var dragX = 0f
    private var dragY = 0f
    private var dragging = false
    private var moved = false
    private var choosing = false
    private var appliedWidth = -1f
    private var appliedSize = -1
    private var appliedMenu = false
    private val appearancePrefs by lazy { getSharedPreferences("qtools_ui", MODE_PRIVATE) }
    private fun overlayAccent(): Int = if(config.color!="theme") config.textColor else OverlayPolicy.themeColor(
        try { JSONObject(appearancePrefs.getString("appearance","{}") ?: "{}").optString("accent","Ice") } catch (_:Exception) { "Ice" })
    private var commandPendingUntil = 0L
    private val menuTimeout = Runnable {
        if (choosing && !stopping && OverlayRuntime.reading?.token == token && Settings.canDrawOverlays(this) &&
            readConfig().enabled &&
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
    private val checkpointRender=Runnable{if(!stopping&&token!=0L)safeRender()}
    private val checkpointObserver:()->Unit={
        handler.removeCallbacks(checkpointRender)
        handler.post(checkpointRender)
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!stopping) {
                safeRender()
                if (!stopping) handler.postDelayed(this, PerformanceCadence.OVERLAY_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // A Service has no attached Display. Create the window context lazily,
        // only when the user has granted permission and the overlay is needed.
        notifications = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "QTools monitoring", NotificationManager.IMPORTANCE_LOW))
        OverlayRuntime.subscribe(checkpointObserver)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if(intent==null){
            if(recovering)return START_STICKY
            val reading=OverlayRuntime.reading
            if(reading!=null&&reading.active){
                return onStartCommand(Intent(this,FpsOverlayService::class.java).setAction(ACTION_START).putExtra("token",reading.token),flags,startId)
            }
            recovering=true;stopping=false
            try{startForegroundCompat(notification("Recovering monitoring session"))}catch(e:Exception){
                recovering=false;recordError("Foreground recovery",e);terminate(false);return START_NOT_STICKY
            }
            QToolsRuntime.get(this).recoverExisting{recovered->
                recovering=false
                if(stopping){if(recovered!=0L&&token==0L)OverlayRuntime.requestStop(recovered)}
                else if(recovered==0L)terminate(false)
                else onStartCommand(Intent(this,FpsOverlayService::class.java).setAction(ACTION_START).putExtra("token",recovered),0,lastStartId)
            }
            return START_STICKY
        }
        val incoming = intent.getLongExtra("token", 0L)
        if (intent.action != ACTION_START) {
            if(recovering&&intent.action==ACTION_STOP&&incoming==0L){terminate(false);return START_NOT_STICKY}
            if (incoming != token || token == 0L || OverlayRuntime.reading?.token != token) {
                if (token == 0L&&!recovering) stopSelf()
                return if(recovering||OverlayRuntime.reading?.token==token&&token!=0L)START_STICKY else START_NOT_STICKY
            }
            when (intent.action) {
                ACTION_STOP -> { terminate(true); return START_NOT_STICKY }
                ACTION_HIDE -> OverlaySettings.save(this, readConfig().let { it.copy(enabled = !it.enabled) })
                ACTION_RECORD -> { cancelMenu(); sendRecording(if (isRecording()) -1 else 0); resizeWidget() }
            }
            safeRender()
            return if(stopping)START_NOT_STICKY else START_STICKY
        }
        if (OverlayRuntime.reading?.token != incoming || incoming == 0L) {
            if (token == 0L) {
                // Fulfil startForegroundService's deadline even if start was cancelled before delivery.
                try { startForegroundCompat(notification("Session ended")) } catch (_: Exception) {}
                terminate(false)
            }
            return if(token!=0L&&OverlayRuntime.reading?.token==token)START_STICKY else START_NOT_STICKY
        }
        cancelMenu()
        token = incoming
        commandPendingUntil = 0L
        stopping = false
        config = readConfig()
        notificationKey = ""
        try {
            startForegroundCompat(notification("Monitoring armed"))
        } catch (error: Exception) {
            recordError("Foreground service startup", error)
            terminate(true)
            return START_NOT_STICKY
        }
        handler.removeCallbacks(checkpointRender)
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_STICKY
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
        if (reading == null || reading.token != token || !reading.active) {
            terminate(false)
            return
        }
        val json = reading.parsed
        config = readConfig()
        val state = json.optString("state")
        val target = json.optString("packageName").takeUnless { it == "null" || it.isBlank() }
        // This field is the resolved primary window, not raw activity focus.
        val primary = json.optString("foregroundPackage").takeUnless { it == "null" || it.isBlank() }
        val permission = Settings.canDrawOverlays(this)
        val screenOn = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive &&
            !(getSystemService(KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        val sampleNs = json.optLong("sampledAtNs", 0L)
        val sampleAge = if (sampleNs > 0) (System.nanoTime() - sampleNs) / 1_000_000 else Long.MAX_VALUE
        val age = max(SystemClock.elapsedRealtime() - reading.receivedMs, sampleAge)
        val mode = OverlayPolicy.displayMode(config.enabled, permission, screenOn, state, target, primary, age)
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
        val key = status + config.enabled + recordingActive
        if (notificationKey != key) {
            notifications.notify(ID, notification(if (recordingActive) "Recording • " + status else status))
            notificationKey = key
        }
        if (!show) { cancelMenu(); removeWidget(); return }
        if (widget == null && SystemClock.elapsedRealtime() < retryWindowAt) return
        try {
            if (widget == null) createWidget()
            val view = widget ?: return
            val p = params ?: return
            // Never carry previous game values or graph into the waiting overlay.
            val live = mode == OverlayPolicy.DisplayMode.LIVE
            OverlayRuntime.demand(token, if (live && !choosing) config else null)
            val hardware = if (live && !choosing && config.addOnCount > 0) OverlayRuntime.hardwareValues?.takeIf { it.token == token } else null
            view.update(if (live) json else JSONObject(), config, recording, choosing, hardware, overlayAccent())
            // Readings can change the measured width, but never resize under a dragging finger.
            if (!dragging && (appliedSize != config.size || appliedMenu != choosing ||
                (!choosing && appliedWidth != view.pillWidth))) {
                sizeAndFlags(p)
                restorePosition(p)
                wm.updateViewLayout(view, p)
            }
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
        OverlayRuntime.reading?.parsed?.optJSONObject("recording")?.optBoolean("active") == true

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
            val scale = min(v.width / OverlayPolicy.MENU_WIDTH, v.height / OverlayPolicy.MENU_HEIGHT)
            if (scale > 0) {
                val option = OverlayPolicy.durationOption(x / scale, y / scale) ?: return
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
        val baseWidth = if (choosing) OverlayPolicy.MENU_WIDTH else widget?.pillWidth ?: OverlayPolicy.MIN_PILL_WIDTH
        val baseHeight = if (choosing) OverlayPolicy.MENU_HEIGHT else OverlayPolicy.PILL_HEIGHT
        appliedWidth=baseWidth; appliedSize=config.size; appliedMenu=choosing
        val density = windowContext.resources.displayMetrics.density
        val fit = min(if (choosing) 1f else scale, min(max(1, area.width()) / (baseWidth * density), max(1, area.height()) / (baseHeight * density)))
        p.width = max(1, min(dp(baseWidth * fit), max(1, area.width())))
        p.height = max(1, min(dp(baseHeight * fit), max(1, area.height())))
        p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        p.alpha = 1f
    }

    private fun restorePosition(p: WindowManager.LayoutParams) {
        val area = bounds()
        val orientation = if (windowContext.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"
        p.x = area.left + OverlayPolicy.position(prefs.getFloat(orientation + "x", 0.04f), area.width() - p.width)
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
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true; moved = false; dragX = event.rawX; dragY = event.rawY; startX = p.x; startY = p.y; true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener false
                    if (!moved && kotlin.math.hypot((event.rawX-dragX).toDouble(), (event.rawY-dragY).toDouble()) < android.view.ViewConfiguration.get(v.context).scaledTouchSlop) return@setOnTouchListener true
                    moved = true
                    if (choosing) { cancelMenu(); dragging = false; resizeWidget(); return@setOnTouchListener true }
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
        OverlayRuntime.demand(token, null)
        val v = widget
        widget = null; params = null; dragging = false
        if (v != null) try { wm.removeViewImmediate(v) } catch (_: Exception) {}
    }

    private fun terminate(stopMonitor: Boolean) {
        if (stopping) return
        stopping = true
        handler.removeCallbacks(checkpointRender)
        handler.removeCallbacks(tick)
        cancelMenu()
        removeWidget()
        if (stopMonitor) OverlayRuntime.requestStop(token)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStartId)
    }

    override fun onTaskRemoved(rootIntent:Intent?) {
        // A Recents swipe is not a user request to stop a running FPS session.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        OverlayRuntime.unsubscribe(checkpointObserver)
        handler.removeCallbacks(checkpointRender)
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
        private var segments = listOf("— FPS")
        var pillWidth = OverlayPolicy.MIN_PILL_WIDTH
            private set
        private var fpsAccent = OverlayPolicy.themeColor("Ice")
        private var style=OverlaySettings()
        private var menu=false
        private var recording=false
        private val normalTypeface=Typeface.create("sans-serif",Typeface.NORMAL)
        private val boldTypeface=Typeface.create("sans-serif",Typeface.BOLD)
        fun update(j:JSONObject,settings:OverlaySettings,record:JSONObject?,choosingDuration:Boolean,hardware:OverlayRuntime.HardwareValues?,accent:Int){
            val number=j.optDouble("fps",Double.NaN)
            val nextFps=if(number.isFinite())String.format(Locale.US,"%.0f",number)else "-"
            val active=record?.optBoolean("active")==true
            val now = SystemClock.elapsedRealtime()
            val next = OverlayPolicy.segments(nextFps,settings.showMetricLabels,
                if(settings.cpuUsage) OverlayPolicy.metricText(hardware?.usage,now,true) else null,
                if(settings.cpuTemperature) OverlayPolicy.metricText(hardware?.temperature,now,false) else null,
                if(settings.gpuUsage) OverlayPolicy.metricText(hardware?.gpuUsage,now,true) else null,
                if(settings.gpuTemperature) OverlayPolicy.metricText(hardware?.gpuTemperature,now,false) else null,
                if(settings.batteryTemperature) OverlayPolicy.metricText(hardware?.battery,now,false) else null,
                if(settings.batteryPower) OverlayPolicy.powerText(hardware?.power,now) else null)
            if(segments==next&&style==settings&&menu==choosingDuration&&recording==active&&fpsAccent==accent)return
            segments=next;style=settings;menu=choosingDuration;recording=active;fpsAccent=accent
            paint.textSize=OverlayPolicy.METRIC_TEXT_SIZE
            var measured=2*OverlayPolicy.PILL_PADDING
            for((i,segment) in segments.withIndex()){
                paint.typeface=if(i==0)boldTypeface else normalTypeface
                if(i>0)measured+=paint.measureText(OverlayPolicy.SEPARATOR)
                measured+=paint.measureText(segment)
            }
            pillWidth=max(OverlayPolicy.MIN_PILL_WIDTH,kotlin.math.ceil(measured))
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat(); val h = height.toFloat()
            val baseW = if (menu) OverlayPolicy.MENU_WIDTH else pillWidth
            val baseH = if (menu) OverlayPolicy.MENU_HEIGHT else OverlayPolicy.PILL_HEIGHT
            val scale = min(w / baseW, h / baseH)
            canvas.save()
            canvas.scale(scale, scale)
            paint.color = OverlayPolicy.backgroundColor(style.opacity, recording&&!menu); paint.style = Paint.Style.FILL
            val radius=if(menu)8f else baseH/2f
            canvas.drawRoundRect(0f, 0f, baseW, baseH, radius, radius, paint)
            val accent = fpsAccent
            fun text(s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
                paint.color = color; paint.alpha = 255; paint.textSize = size
                paint.typeface = if(bold)boldTypeface else normalTypeface
                canvas.drawText(s, x, y, paint)
            }
            if (menu) {
                paint.textAlign = Paint.Align.CENTER
                text("Minutes", baseW / 2f, 11f, 9f, accent)
                for ((i, duration) in listOf(5,10,15,20).withIndex()) {
                    val x = i * OverlayPolicy.MENU_CELL
                    paint.color = Color.argb(OverlayPolicy.backgroundAlpha(style.opacity),48,48,50)
                    canvas.drawRoundRect(x+2f,15f,x+OverlayPolicy.MENU_CELL-2f,42f,5f,5f,paint)
                    text(duration.toString(),x+OverlayPolicy.MENU_CELL/2f,33f,12f,accent,true)
                }
                paint.textAlign = Paint.Align.LEFT
                canvas.restore()
                return
            }
            paint.textAlign = Paint.Align.LEFT
            paint.textSize=OverlayPolicy.METRIC_TEXT_SIZE
            paint.typeface=boldTypeface
            val metricBaseline=baseH/2f-(paint.ascent()+paint.descent())/2f
            var x=OverlayPolicy.PILL_PADDING
            for((i,segment) in segments.withIndex()){
                if(i>0){
                    text(OverlayPolicy.SEPARATOR,x,metricBaseline,OverlayPolicy.METRIC_TEXT_SIZE,0xffaaaaaa.toInt())
                    x+=paint.measureText(OverlayPolicy.SEPARATOR)
                }
                text(segment,x,metricBaseline,OverlayPolicy.METRIC_TEXT_SIZE,if(i==0)accent else 0xffeeeeee.toInt(),i==0)
                x+=paint.measureText(segment)
            }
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
    }
}
