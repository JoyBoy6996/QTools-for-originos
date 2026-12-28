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
    private var secondaryView: FpsView? = null
    private var secondaryParams: WindowManager.LayoutParams? = null
    private var secondaryDragging = false
    private var mainBounds:Rect?=null
    private var secondaryBounds:Rect?=null
    private var appliedHeight = -1f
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
                ACTION_RECORD -> if (readConfig().enabled || isRecording()) { cancelMenu(); sendRecording(if (isRecording()) -1 else 0); resizeWidget() }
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
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("QTools • FPS monitor")
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)

            .addAction(Notification.Action.Builder(null, "Stop monitor", action(ACTION_STOP, 13)).build())
        if (readConfig().enabled || isRecording()) builder.addAction(Notification.Action.Builder(null, if (isRecording()) "Stop recording" else "Record manually", action(ACTION_RECORD, 14)).build())
        return builder.build()
    }

    private fun recordError(stage: String, error: Exception) {
        Log.e("QToolsOverlay", stage, error)
        prefs.edit().putString("last_error", "$stage: ${error.javaClass.simpleName}: ${error.message ?: "No details"}").apply()
    }

    private fun safeRender() {
        try { render() }
        catch (error: Exception) {
            recordError("Overlay update", error)
            removeWidget(); removeSecondary()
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
        val secondaryMode = OverlayPolicy.displayMode(config.secondary.enabled, permission, screenOn, state, target, primary, age)
        val status = when {
            !permission && (config.enabled || config.secondary.enabled) -> "Overlay permission required • monitoring continues"
            age > 2000 -> "Waiting for fresh monitoring data"
            mode == OverlayPolicy.DisplayMode.LIVE -> "Monitoring " + (target ?: "app")
            show -> "Overlay ready • waiting for app data"
            else -> "Monitoring • " + state.replace('_', ' ')
        }
        val recording = json.optJSONObject("recording")
        val recordingActive = recording?.optBoolean("active") == true
        val key = status + config.enabled + config.secondary.enabled + recordingActive
        if (notificationKey != key) {
            notifications.notify(ID, notification(if (recordingActive) "Recording • " + status else status))
            notificationKey = key
        }
        val live = mode == OverlayPolicy.DisplayMode.LIVE
        val secondaryLive = secondaryMode == OverlayPolicy.DisplayMode.LIVE
        // Device-wide metrics do not depend on a rendered frame or foreground package.
        // WAITING still denotes an active, visible HUD; HIDDEN stops all HUD-only demand.
        val wanted = OverlayPolicy.hardwareMetrics(mode,config.metrics,secondaryMode,config.secondary.metrics)
        OverlayRuntime.demand(token, wanted)
        val hardware = OverlayRuntime.hardwareValues?.takeIf { it.token == token }?.groups ?: emptyMap()
        if (!show) { cancelMenu(); removeWidget() }
        if (secondaryMode == OverlayPolicy.DisplayMode.HIDDEN) removeSecondary()
        if (SystemClock.elapsedRealtime() < retryWindowAt) return
        try {
            if (show) {
                if (widget == null) createWidget()
                val view = widget ?: return
                val p = params ?: return
                view.update(if (live) json else JSONObject(), config.mainStyle(), recordingActive, choosing, hardware, overlayAccent())
                if (!dragging && (mainBounds!=bounds() || appliedSize != config.size || appliedMenu != choosing ||
                    (!choosing && (appliedWidth != view.pillWidth || appliedHeight != view.hudHeight)))) {
                    sizeAndFlags(p); restorePosition(p); wm.updateViewLayout(view, p); mainBounds=bounds()
                }
            }
            if (secondaryMode != OverlayPolicy.DisplayMode.HIDDEN) {
                ensureWindowContext()
                val style = config.secondary
                val view = secondaryView ?: createSecondary()
                val p = secondaryParams ?: return
                view.update(if (secondaryLive) json else JSONObject(), style, false, false, hardware,
                    if(style.color=="theme") OverlayPolicy.themeColor(try{JSONObject(appearancePrefs.getString("appearance","{}")?:"{}").optString("accent","Ice")}catch(_:Exception){"Ice"}) else OverlayPolicy.colorArgb(style.color))
                if (!secondaryDragging) {
                    val oldW=p.width; val oldH=p.height
                    fitWindow(p,view.pillWidth,view.hudHeight,0.75f+0.75f*style.size/100f)
                    if(oldW!=p.width||oldH!=p.height||secondaryBounds!=bounds()){ restorePosition(p,"secondary");wm.updateViewLayout(view,p);secondaryBounds=bounds() }
                }
            }
        } catch (error: Exception) {
            recordError("Overlay window", error)
            removeWidget(); removeSecondary()
            retryWindowAt = SystemClock.elapsedRealtime() + 2_000
        }
    }

    private fun dp(value: Float): Int = (value * windowContext.resources.displayMetrics.density + 0.5f).toInt()

    private fun bounds(): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            val currentInsets=widget?.rootWindowInsets?:secondaryView?.rootWindowInsets?:metrics.windowInsets
            val insets = currentInsets.getInsets(WindowInsets.Type.systemBars())
            val cutout = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout())
            return Rect(metrics.bounds.left + max(insets.left,cutout.left), metrics.bounds.top + max(insets.top,cutout.top),
                metrics.bounds.right - max(insets.right,cutout.right), metrics.bounds.bottom - max(insets.bottom,cutout.bottom))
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
        val baseWidth = if (choosing) OverlayPolicy.MENU_WIDTH else widget?.pillWidth ?: OverlayPolicy.MIN_PILL_WIDTH
        val baseHeight = if (choosing) OverlayPolicy.MENU_HEIGHT else widget?.hudHeight ?: OverlayPolicy.PILL_HEIGHT
        appliedWidth=baseWidth; appliedHeight=baseHeight; appliedSize=config.size; appliedMenu=choosing
        fitWindow(p,baseWidth,baseHeight,if(choosing)1f else scale)
    }

    private fun fitWindow(p:WindowManager.LayoutParams,baseWidth:Float,baseHeight:Float,scale:Float) {
        val area=bounds()
        val density = windowContext.resources.displayMetrics.density
        val fit = min(scale, min(max(1, area.width()) / (baseWidth * density), max(1, area.height()) / (baseHeight * density)))
        p.width = max(1, min(dp(baseWidth * fit), max(1, area.width())))
        p.height = max(1, min(dp(baseHeight * fit), max(1, area.height())))
        p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if(Build.VERSION.SDK_INT>=30)p.setFitInsetsTypes(0)
        p.alpha = 1f
    }

    private fun restorePosition(p: WindowManager.LayoutParams, prefix:String="") {
        val area = bounds()
        val orientation = if (windowContext.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"
        p.x = area.left + OverlayPolicy.position(prefs.getFloat(prefix + orientation + "x", 0.04f), area.width() - p.width)
        p.y = area.top + OverlayPolicy.position(prefs.getFloat(prefix + orientation + "y", if(prefix.isEmpty())0.04f else 0.85f), area.height() - p.height)
    }

    private fun savePosition(p: WindowManager.LayoutParams, prefix:String="") {
        val area = bounds()
        val orientation = if (windowContext.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"
        prefs.edit().putFloat(prefix + orientation + "x", OverlayPolicy.fraction(p.x - area.left, area.width() - p.width))
            .putFloat(prefix + orientation + "y", OverlayPolicy.fraction(p.y - area.top, area.height() - p.height)).apply()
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

    private fun createSecondary(): FpsView {
        val v=FpsView(true)
        val p=WindowManager.LayoutParams(1,1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT)
        p.gravity=Gravity.TOP or Gravity.LEFT; p.setTitle("QTools live metrics")
        fitWindow(p,OverlayPolicy.MIN_PILL_WIDTH,OverlayPolicy.PILL_HEIGHT,1f);restorePosition(p,"secondary")
        var dx=0f;var dy=0f;var sx=0;var sy=0;var movedSecondary=false
        v.setOnTouchListener { _,event ->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{secondaryDragging=true;movedSecondary=false;dx=event.rawX;dy=event.rawY;sx=p.x;sy=p.y;true}
                MotionEvent.ACTION_MOVE->{if(!secondaryDragging)return@setOnTouchListener false;if(!movedSecondary&&kotlin.math.hypot((event.rawX-dx).toDouble(),(event.rawY-dy).toDouble())<android.view.ViewConfiguration.get(v.context).scaledTouchSlop)return@setOnTouchListener true;movedSecondary=true;val area=bounds();p.x=(sx+(event.rawX-dx).toInt()).coerceIn(area.left,max(area.left,area.right-p.width));p.y=(sy+(event.rawY-dy).toInt()).coerceIn(area.top,max(area.top,area.bottom-p.height));try{wm.updateViewLayout(v,p)}catch(_:Exception){removeSecondary()};true}
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{secondaryDragging=false;if(movedSecondary)savePosition(p,"secondary");true}
                else->true
            }
        }
        wm.addView(v,p); secondaryView=v;secondaryParams=p
        return v
    }
    private fun removeSecondary(){
        val v=secondaryView;secondaryView=null;secondaryParams=null;secondaryDragging=false;secondaryBounds=null
        if(v!=null)try{wm.removeViewImmediate(v)}catch(_:Exception){}
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Recreate to use the new usable display bounds and saved orientation-specific position.
        removeWidget(); removeSecondary()
        retryWindowAt = 0L
        if (!stopping) safeRender()
    }

    private fun removeWidget() {
        val v = widget
        widget = null; params = null; dragging = false; mainBounds=null
        if (v != null) try { wm.removeViewImmediate(v) } catch (_: Exception) {}
    }

    private fun terminate(stopMonitor: Boolean) {
        if (stopping) return
        stopping = true
        handler.removeCallbacks(checkpointRender)
        handler.removeCallbacks(tick)
        cancelMenu()
        removeWidget(); removeSecondary(); OverlayRuntime.demand(token,emptySet())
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
        removeWidget(); removeSecondary(); OverlayRuntime.demand(token,emptySet())
        if (!stopping) OverlayRuntime.requestStop(token)
        stopping = true
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class FpsView(private val secondary:Boolean=false) : View(windowContext) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var rows = emptyList<List<String>>()
        private var values = emptyMap<String,String>()
        var pillWidth = OverlayPolicy.MIN_PILL_WIDTH
            private set
        var hudHeight=OverlayPolicy.PILL_HEIGHT
            private set
        private var fpsAccent = OverlayPolicy.themeColor("Ice")
        private var style=HudStyle()
        private var menu=false
        private var recording=false
        private val normalTypeface=Typeface.create("monospace",Typeface.NORMAL)
        private val boldTypeface=Typeface.create("monospace",Typeface.BOLD)
        private val mainTypeface=Typeface.create("sans-serif",Typeface.NORMAL)
        private val mainBoldTypeface=Typeface.create("sans-serif",Typeface.BOLD)
        private val fpsHistory=ArrayDeque<Double>()
        private val frameHistory=ArrayDeque<Double>()
        private var lastSample=0L
        private var lastTarget=""
        private fun chars(n:Int):Float = n*7.2f
        private fun label(id:String)=if(style.showMetricLabels||secondary)HudPolicy.label(id,secondary) else ""
        private val mainFontWidths=mutableMapOf<Pair<String,Boolean>,Float>()
        private fun slot(id:String):Float {
            if(secondary)return chars(HudPolicy.cells(id,secondary)+label(id).length)+(if(label(id).isNotEmpty())3f else 0f)+4f
            val labels=style.showMetricLabels
            return mainFontWidths.getOrPut(id to labels){
                // Reserve the same space for every reading, including a dash or a digit transition.
                // The font guard is evaluated once per metric/label setting, not on each sample.
                val measure=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize=if(id=="fps")HudPolicy.MAIN_FPS_SIZE else HudPolicy.MAIN_TEXT_SIZE
                    typeface=if(id=="fps")mainBoldTypeface else mainTypeface
                    fontFeatureSettings="'tnum'"
                }
                val valueWidth=measure.measureText(HudPolicy.mainWidthSample(id))
                measure.textSize=HudPolicy.MAIN_LABEL_SIZE
                measure.typeface=mainTypeface
                val labelWidth=if(labels)measure.measureText(HudPolicy.mainLabel(id))+HudPolicy.MAIN_LABEL_GAP else 0f
                maxOf(HudPolicy.mainSlot(id,labels),kotlin.math.ceil(valueWidth+labelWidth+1f)+HudPolicy.MAIN_SEPARATOR)
            }
        }
        private var labelWidth=0f
        private var valueWidth=0f
        fun update(j:JSONObject,settings:HudStyle,active:Boolean,choosingDuration:Boolean,hardware:Map<String,JSONObject>,accent:Int){
            val sample=j.optLong("sampledAtNs",0L)
            val target=j.optString("packageName")
            if(sample==0L||target!=lastTarget){fpsHistory.clear();frameHistory.clear();lastSample=0L;lastTarget=target}
            if(sample>0L&&sample!=lastSample){
                lastSample=sample
                fun push(q:ArrayDeque<Double>,v:Double){if(v.isFinite()){q.addLast(v);while(q.size>60)q.removeFirst()}}
                push(fpsHistory,j.optDouble("fps",Double.NaN))
                val frames=j.optJSONArray("frameTimes")
                if(frames!=null&&frames.length()>0){frameHistory.clear(); for(i in maxOf(0,frames.length()-60) until frames.length())push(frameHistory,frames.optDouble(i,Double.NaN))}
            }
            style=settings;menu=choosingDuration;recording=active;fpsAccent=accent
            val requestedScale=.75f+.75f*style.size/100f
            val padding=if(secondary)12f else HudPolicy.MAIN_PADDING_X*2-HudPolicy.MAIN_SEPARATOR
            val available=bounds().width()/windowContext.resources.displayMetrics.density/requestedScale-padding
            rows=HudPolicy.rows(style.metrics,style.layout,secondary,available,::slot)
            val now=SystemClock.elapsedRealtime()
            // FPS JSON is deliberately empty during transitions; device-wide fields retain their own timestamps.
            val raw=hardware
            values=rows.flatten().associateWith{if(secondary)HudPolicy.value(it,j,raw,now,true) else HudPolicy.mainValue(it,j,raw,now)}
            labelWidth=chars(rows.flatten().maxOfOrNull{label(it).length}?:0)
            valueWidth=chars(rows.flatten().maxOfOrNull{HudPolicy.cells(it,secondary)}?:0)
            val content=if(secondary)labelWidth+4f+valueWidth else (rows.maxOfOrNull{row->HudPolicy.mainRowWidth(row,::slot)}?:0f)
            val outerPadding=if(secondary)padding else HudPolicy.MAIN_PADDING_X*2
            pillWidth=max(if(style.metrics.any{it in HudPolicy.graphs})100f else 0f,content+outerPadding).coerceAtLeast(36f)
            hudHeight=max(if(secondary)24f else HudPolicy.MAIN_MIN_HEIGHT,rows.size*(if(secondary)15f else HudPolicy.MAIN_ROW_HEIGHT)+(if(secondary)10f else HudPolicy.MAIN_PADDING_Y*2)+style.metrics.count{it in HudPolicy.graphs}*32f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat(); val h = height.toFloat()
            val baseW = if (menu) OverlayPolicy.MENU_WIDTH else pillWidth
            val baseH = if (menu) OverlayPolicy.MENU_HEIGHT else hudHeight
            val scale = min(w / baseW, h / baseH)
            canvas.save()
            canvas.scale(scale, scale)
            paint.color = OverlayPolicy.backgroundColor(style.opacity, recording&&!menu); paint.style = Paint.Style.FILL
            val radius=if(secondary)6f else if(menu)8f else
                HudPolicy.mainRadius(baseW,baseH,style.layout,rows.size,style.metrics.count{it in HudPolicy.graphs})
            canvas.drawRoundRect(0f, 0f, baseW, baseH, radius, radius, paint)
            val accent = fpsAccent
            fun text(s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
                paint.color = color; paint.alpha = 255; paint.textSize = size
                paint.typeface = if(secondary||menu){if(bold)boldTypeface else normalTypeface}else{if(bold)mainBoldTypeface else mainTypeface}
                paint.fontFeatureSettings=if(secondary||menu)null else "'tnum'"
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
            paint.textAlign=Paint.Align.LEFT
            // Main geometry is selection-dependent, not sample-dependent. Center
            // each row and its text groups inside stable slots.
            fun mainPaint(size:Float,bold:Boolean=false) {
                paint.textSize=size
                paint.typeface=if(bold)mainBoldTypeface else mainTypeface
                paint.fontFeatureSettings="'tnum'"
            }
            fun mainMeasure(value:String,size:Float,bold:Boolean=false):Float {
                mainPaint(size,bold)
                return paint.measureText(value)
            }
            fun mainText(value:String,x:Float,centerY:Float,size:Float,color:Int,bold:Boolean=false) {
                mainPaint(size,bold)
                val baseline=centerY-(paint.ascent()+paint.descent())/2f
                text(value,x,baseline,size,color,bold)
            }
            var y=if(secondary)16f else HudPolicy.MAIN_PADDING_Y+HudPolicy.MAIN_ROW_HEIGHT/2f
            for(row in rows){
                var x=if(secondary)6f else (baseW-HudPolicy.mainRowWidth(row,::slot))/2f
                for((index,id) in row.withIndex()){
                    val value=values[id]?:"—"
                    if(secondary){
                        val label=label(id)
                        text(label,x,y,12f,accent)
                        text(value.take(HudPolicy.cells(id,secondary)),x+labelWidth+4f,y,12f,accent,true)
                    }else{
                        val label=if(style.showMetricLabels)HudPolicy.mainLabel(id) else ""
                        val bold=id=="fps"
                        val size=if(bold)HudPolicy.MAIN_FPS_SIZE else HudPolicy.MAIN_TEXT_SIZE
                        val cell=slot(id)-HudPolicy.MAIN_SEPARATOR
                        val labelWidth=if(label.isEmpty())0f else mainMeasure(label,HudPolicy.MAIN_LABEL_SIZE)
                        val gap=if(label.isEmpty())0f else HudPolicy.MAIN_LABEL_GAP
                        val budget=(cell-labelWidth-gap).coerceAtLeast(1f)
                        val natural=mainMeasure(value,size,bold)
                        val fitted=if(natural>budget)size*budget/natural else size
                        val valueWidth=if(fitted==size)natural else minOf(budget,mainMeasure(value,fitted,bold))
                        val start=x+(cell-labelWidth-gap-valueWidth).coerceAtLeast(0f)/2f
                        if(bold){
                            mainText(value,start,y,fitted,accent,true)
                            if(label.isNotEmpty())mainText(label,start+valueWidth+gap,y,HudPolicy.MAIN_LABEL_SIZE,0xffcccccc.toInt())
                        }else{
                            if(label.isNotEmpty())mainText(label,start,y,HudPolicy.MAIN_LABEL_SIZE,0xffcccccc.toInt())
                            mainText(value,start+labelWidth+gap,y,fitted,accent)
                        }
                        if(index<row.lastIndex){
                            val dividerX=x+cell+HudPolicy.MAIN_SEPARATOR/2f
                            paint.color=0xff666666.toInt()
                            paint.strokeWidth=0.8f
                            canvas.drawLine(dividerX,y-HudPolicy.MAIN_DIVIDER_HEIGHT/2f,dividerX,y+HudPolicy.MAIN_DIVIDER_HEIGHT/2f,paint)
                        }
                    }
                    x+=slot(id)
                }
                y+=if(secondary)15f else HudPolicy.MAIN_ROW_HEIGHT
            }
            if(!secondary)y=HudPolicy.MAIN_PADDING_Y+rows.size*HudPolicy.MAIN_ROW_HEIGHT+9f
            for(id in style.metrics.filter{it in HudPolicy.graphs}){
                val samples=if(id=="fpsGraph")fpsHistory.toList() else frameHistory.toList()
                text(if(id=="fpsGraph")"FPS" else "ms",if(secondary)6f else HudPolicy.MAIN_PADDING_X,y,9f,accent)
                val top=y+3f;val gh=19f
                val ceiling=max(if(id=="fpsGraph")144.0 else 33.3,samples.maxOrNull()?:0.0)
                paint.color=accent;paint.strokeWidth=1.3f
                for(i in 1 until samples.size){
                    fun xx(k:Int)=6f+(baseW-12f)*k/59f
                    fun yy(k:Int)=top+gh-(samples[k]/ceiling).coerceIn(0.0,1.0).toFloat()*gh
                    canvas.drawLine(xx(i-1),yy(i-1),xx(i),yy(i),paint)
                }
                y+=32f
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
