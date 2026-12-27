package com.qtools.originos

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.provider.Settings
import android.view.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** User-enabled floating controls; no boot start, no reusable projection permission. */
class ScreenRecorderService:Service(){
    companion object{
        private const val CHANNEL="qtools_screen_recorder"
        private const val NOTIFICATION=48121
        private const val PATH="Movies/QTools/"
        @Volatile internal var phase="off"
            private set
        @Volatile internal var config:RecorderConfig?=null
            private set
        @Volatile private var message=""
        @Volatile private var dimensions=""
        @Volatile private var started=0L
        @Volatile private var accumulated=0L
        private fun elapsed()=ScreenRecorderPolicy.elapsed(SystemClock.elapsedRealtime(),started,accumulated,phase=="recording")
        internal fun videoUri(id:String):Uri=ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,id.toLong().also{require(it>0)})
        internal fun history(c:Context):List<JSONObject>{
            if(Build.VERSION.SDK_INT<29)return emptyList()
            val cols=arrayOf(MediaStore.Video.Media._ID,MediaStore.Video.Media.DISPLAY_NAME,MediaStore.Video.Media.SIZE,MediaStore.Video.Media.DURATION)
            return c.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,cols,
                "${MediaStore.Video.Media.RELATIVE_PATH}=? AND ${MediaStore.Video.Media.IS_PENDING}=0 AND ${MediaStore.Video.Media.OWNER_PACKAGE_NAME}=?",
                arrayOf(PATH,c.packageName),"${MediaStore.Video.Media.DATE_ADDED} DESC")?.use{cursor->
                buildList{while(cursor.moveToNext()&&size<100)add(JSONObject().put("id",cursor.getLong(0).toString()).put("name",cursor.getString(1)).put("bytes",cursor.getLong(2)).put("duration",cursor.getLong(3)))}
            }?:emptyList()
        }
        internal fun snapshot(c:Context)=JSONObject().put("phase",phase).put("message",message).put("dimensions",dimensions)
            .put("elapsed",elapsed()).put("config",config?.raw?:JSONObject.NULL).put("overlay",Settings.canDrawOverlays(c)).toString()
    }
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private var wm:WindowManager?=null
    private var bar:LinearLayout?=null
    private var layout:WindowManager.LayoutParams?=null
    private var record:TextView?=null
    private var pause:TextView?=null
    private var timer:TextView?=null
    private var projection:MediaProjection?=null
    private var display:VirtualDisplay?=null
    private var recorder:MediaRecorder?=null
    private var playback:RecorderPlaybackAudio?=null
    private var video:File?=null
    private var audio:File?=null
    private var requestedOff=false
    private var captureLandscape=false
    private var startedRecorder=false
    private var performanceId:String?=null
    private var thermalListener:PowerManager.OnThermalStatusChangedListener?=null
    private val tick=object:Runnable{
        override fun run(){
            val seconds=elapsed()/1000
            timer?.text=String.format(java.util.Locale.US,"%02d:%02d",seconds/60,seconds%60)
            if(!Settings.canDrawOverlays(this@ScreenRecorderService)){disable();return}
            if(phase!="off")main.postDelayed(this,1000)
        }
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate(){
        super.onCreate()
        checkNotNull(getSystemService(NotificationManager::class.java)).createNotificationChannel(NotificationChannel(CHANNEL,"Screen recorder",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        try{
            when(intent?.action){
                "enable"->if(phase=="off"){
                    config=RecorderConfig.parse(intent.getStringExtra("config")?:error("Settings missing"))
                    check(Settings.canDrawOverlays(this)){"Overlay permission required"}
                    message="";dimensions="";requestedOff=false;phase="ready";foreground(false);showOverlay();main.post(tick)
                }
                "approved"->if(phase=="consent"){
                    val data=if(Build.VERSION.SDK_INT>=33)intent.getParcelableExtra("approval",Intent::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>("approval")
                    checkNotNull(data){"Capture permission missing"};begin(data)
                }
                "cancelConsent"->if(phase=="consent"){phase="ready";message="Capture cancelled";refresh()}
                "record"->toggleRecord()
                "pause"->togglePause()
                "disable"->disable()
            }
        }catch(e:Exception){message=e.message?:"Recorder unavailable";if(phase=="preparing"||phase=="recording"||phase=="paused")stopCapture() else disable()}
        return START_NOT_STICKY
    }
    private fun notification():Notification{
        fun operation(action:String,request:Int)=PendingIntent.getService(this,request,Intent(this,ScreenRecorderService::class.java).setAction(action),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open=PendingIntent.getActivity(this,48120,packageManager.getLaunchIntentForPackage(packageName)?:Intent(),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.presence_video_online).setContentTitle("QTools Screen Recorder")
            .setContentText(when(phase){"recording"->"Recording";"paused"->"Paused";"saving"->"Saving video";"preparing"->"Preparing recording";else->"Floating controls enabled"})
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
        if(phase=="recording"||phase=="paused")n.addAction(Notification.Action.Builder(null,if(phase=="paused")"Resume" else "Pause",operation("pause",48122)).build())
        n.addAction(Notification.Action.Builder(null,"Turn off",operation("disable",48123)).build())
        return n.build()
    }
    private fun foreground(capture:Boolean){
        if(Build.VERSION.SDK_INT>=34){
            var type=ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if(capture){type=type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                if(config?.audio in setOf("mic","both"))type=type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE}
            startForeground(NOTIFICATION,notification(),type)
        }else if(Build.VERSION.SDK_INT>=29){
            var type=if(capture)ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            if(capture&&Build.VERSION.SDK_INT>=30&&config?.audio in setOf("mic","both"))type=type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(NOTIFICATION,notification(),type)
        }else startForeground(NOTIFICATION,notification())
    }
    @Suppress("DEPRECATION")
    private fun windowBounds(manager:WindowManager):android.graphics.Rect{
        if(Build.VERSION.SDK_INT>=30)return manager.currentWindowMetrics.bounds
        val point=android.graphics.Point();manager.defaultDisplay.getRealSize(point)
        return android.graphics.Rect(0,0,point.x,point.y)
    }
    private fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    private fun showOverlay(){
        val manager=checkNotNull(getSystemService(WindowManager::class.java));wm=manager
        val row=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(4),dp(2),dp(4),dp(2))
            background=GradientDrawable().apply{setColor(0xED141414.toInt());cornerRadius=dp(24).toFloat()}
        }
        fun control(label:String,description:String,action:()->Unit)=TextView(this).apply{
            text=label;contentDescription=description;textSize=20f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
            layoutParams=LinearLayout.LayoutParams(dp(42),dp(42));setOnClickListener{action()}
        }
        record=control("●","Record"){toggleRecord()}.apply{setTextColor(0xFFFF565F.toInt())};row.addView(record)
        pause=control("Ⅱ","Pause"){togglePause()};row.addView(pause)
        timer=TextView(this).apply{text="00:00";textSize=14f;setTextColor(Color.WHITE);gravity=Gravity.CENTER;setPadding(dp(6),0,dp(10),0)};row.addView(timer)
        val lp=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.TRANSLUCENT)
        lp.gravity=Gravity.TOP or Gravity.LEFT;lp.x=dp(16);lp.y=dp(88)
        layout=lp
        var x=0f;var y=0f;var sx=0;var sy=0
        timer?.setOnTouchListener{_,e->when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;sx=lp.x;sy=lp.y;true}
            MotionEvent.ACTION_MOVE->{
                val bounds=windowBounds(manager)
                lp.x=(sx+(e.rawX-x).toInt()).coerceIn(0,(bounds.width()-row.width).coerceAtLeast(0))
                lp.y=(sy+(e.rawY-y).toInt()).coerceIn(0,(bounds.height()-row.height).coerceAtLeast(0))
                runCatching{manager.updateViewLayout(row,lp)};true
            }
            else->true
        }}
        manager.addView(row,lp);bar=row;refresh()
    }
    private fun refresh(){
        record?.text=if(phase in setOf("recording","paused"))"■" else "●"
        record?.contentDescription=if(phase in setOf("recording","paused"))"Stop" else "Record"
        record?.isEnabled=phase in setOf("ready","recording","paused")
        pause?.text=if(phase=="paused")"▶" else "Ⅱ";pause?.contentDescription=if(phase=="paused")"Resume" else "Pause"
        pause?.isEnabled=phase in setOf("recording","paused");pause?.alpha=if(pause?.isEnabled==true)1f else .4f
        checkNotNull(getSystemService(NotificationManager::class.java)).notify(NOTIFICATION,notification())
    }
    private fun toggleRecord(){
        if(phase=="ready"){
            val rotation=checkNotNull(getSystemService(DisplayManager::class.java)).getDisplay(Display.DEFAULT_DISPLAY)?.rotation
            captureLandscape=rotation==Surface.ROTATION_90||rotation==Surface.ROTATION_270
            phase="consent";message="";refresh()
            try{startActivity(Intent(this,RecorderConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            catch(e:Exception){phase="ready";message=e.message?:"Open QTools and retry";refresh()}
        }else if(phase in setOf("recording","paused"))stopCapture()
    }
    private fun begin(data:Intent){
        val c=checkNotNull(config);phase="preparing";refresh();foreground(true)
        val p=checkNotNull(getSystemService(MediaProjectionManager::class.java)).getMediaProjection(Activity.RESULT_OK,data)?:error("Capture denied")
        projection=p
        p.registerCallback(object:MediaProjection.Callback(){
            override fun onStop(){if(projection===p&&phase in setOf("preparing","recording","paused")){message="Screen sharing ended";stopCapture()}}
        },main)
        val d=checkNotNull(getSystemService(DisplayManager::class.java)).getDisplay(Display.DEFAULT_DISPLAY)?:error("Display unavailable")
        val landscape=captureLandscape
        val mode=d.supportedModes.maxByOrNull{it.physicalWidth.toLong()*it.physicalHeight}?:d.mode
        val physical=ScreenRecorderPolicy.Size(mode.physicalWidth,mode.physicalHeight).oriented(landscape)
        worker.execute{
            try{
                val size=if(c.resolution=="phone")physical else {
                    check(DaemonProvider.selected(this)){"Select Access Domain for Game Native"}
                    val j=JSONObject(DaemonClient(this).call("recorder.gameSize",JSONObject().put("pkg",c.pkg),5000))
                    check(!j.isNull("width")&&!j.isNull("height")){"Game output size unavailable. Keep the selected game open or choose Phone Native."}
                    ScreenRecorderPolicy.Size(j.getInt("width"),j.getInt("height"))
                }
                val rate=ScreenRecorderPolicy.bitrate(size.width,size.height,c.fps,c.bitrate)
                val mime=if(c.codec=="hevc")MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
                check(MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any{info->
                    info.isEncoder&&info.isHardwareAccelerated&&info.supportedTypes.any{it.equals(mime,true)}&&runCatching{
                        val cap=info.getCapabilitiesForType(mime).videoCapabilities
                        cap.areSizeAndRateSupported(size.width,size.height,c.fps.toDouble())&&cap.bitrateRange.contains(rate)
                    }.getOrDefault(false)
                }){"Resolution, FPS or bitrate unsupported by the hardware encoder"}
                check(cacheDir.usableSpace>100_000_000){"Not enough free storage"}
                video=File.createTempFile("qtools-rec-",".mp4",cacheDir)
                val r=MediaRecorder();recorder=r
                if(c.audio=="mic")r.setAudioSource(MediaRecorder.AudioSource.MIC)
                r.setVideoSource(MediaRecorder.VideoSource.SURFACE);r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setVideoEncoder(if(c.codec=="hevc")MediaRecorder.VideoEncoder.HEVC else MediaRecorder.VideoEncoder.H264)
                if(c.audio=="mic"){r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);r.setAudioSamplingRate(48000);r.setAudioEncodingBitRate(128000)}
                r.setVideoSize(size.width,size.height);r.setVideoFrameRate(c.fps);r.setVideoEncodingBitRate(rate)
                r.setOutputFile(checkNotNull(video).absolutePath);r.setMaxFileSize((cacheDir.usableSpace/3).coerceAtLeast(10_000_000))
                r.setOnErrorListener{_,_,_->main.post{message="Encoder stopped unexpectedly";stopCapture()}}
                r.setOnInfoListener{_,what,_->if(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED)main.post{stopCapture()}}
                r.prepare()
                display=p.createVirtualDisplay("QTools recording",size.width,size.height,resources.configuration.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,r.surface,null,main)
                if(c.audio in setOf("internal","both")){
                    audio=File.createTempFile("qtools-audio-",".mp4",cacheDir)
                    playback=RecorderPlaybackAudio(p,c.audio,checkNotNull(audio)).also{it.paused=true;it.start()}
                }
                r.start();startedRecorder=true;playback?.paused=false
                main.post{
                    if(phase!="preparing")return@post
                    dimensions="${size.width} × ${size.height} · ${c.fps} FPS target"
                    accumulated=0;started=SystemClock.elapsedRealtime();phase="recording";refresh();watchThermal(c)
                    if(c.performance)worker.execute{startPerformance()}
                }
            }catch(e:Exception){main.post{message=e.message?:"Recording setup failed";stopCapture()}}
        }
    }
    private fun watchThermal(c:RecorderConfig){
        if(c.thermal==0)return
        val pm=checkNotNull(getSystemService(PowerManager::class.java))
        val listener=PowerManager.OnThermalStatusChangedListener{status->if(status>=c.thermal&&phase in setOf("recording","paused")){message="Thermal limit reached";stopCapture()}}
        thermalListener=listener;pm.addThermalStatusListener(java.util.concurrent.Executor{main.post(it)},listener)
        if(pm.currentThermalStatus>=c.thermal){message="Thermal limit reached";stopCapture()}
    }
    private fun togglePause(){
        if(phase !in setOf("recording","paused"))return
        val pauseNow=phase=="recording"
        try{
            if(pauseNow){recorder?.pause();playback?.paused=true;accumulated=elapsed();phase="paused"}
            else{recorder?.resume();playback?.paused=false;started=SystemClock.elapsedRealtime();phase="recording"}
            refresh()
        }catch(e:Exception){message=e.message?:"Pause failed";stopCapture()}
    }
    private fun startPerformance(){
        try{
            val j=JSONObject(QpeMonitorRpc.client(this,"monitorSnapshot") as String)
            check(j.optString("state") in setOf("monitoring","waiting","idle")||j.optJSONObject("recording")!=null){"Start FPS Monitor before enabling performance recording"}
            check(j.optJSONObject("recording")?.optBoolean("active")!=true){"A performance session is already active"}
            val result=JSONObject(QpeMonitorRpc.client(this,"controlRecording",Bundle().apply{putInt("minutes",0)}) as String)
            performanceId=result.optJSONObject("recording")?.optString("id")?.takeIf{it.isNotEmpty()}
        }catch(e:Exception){main.post{message="Video active; performance session unavailable: "+(e.message?:"unknown error")}}
    }
    private fun finishPerformance(){
        val id=performanceId?:return;performanceId=null
        runCatching{
            val current=JSONObject(QpeMonitorRpc.client(this,"monitorSnapshot") as String).optJSONObject("recording")
            if(current?.optString("id")==id&&current.optBoolean("active"))QpeMonitorRpc.client(this,"controlRecording",Bundle().apply{putInt("minutes",-1)})
        }
    }
    private fun stopCapture(){
        if(phase !in setOf("preparing","recording","paused"))return
        accumulated=elapsed();phase="saving";refresh()
        thermalListener?.let{getSystemService(PowerManager::class.java)?.removeThermalStatusListener(it)};thermalListener=null
        worker.execute{
            var saved=false
            var failure:String?=null
            try{
                if(startedRecorder){
                    playback?.paused=true
                    recorder?.stop();saved=true
                    try{playback?.finish()}catch(e:Exception){failure="Video saved without internal audio: "+(e.message?:"audio failed");audio?.delete();audio=null}
                }
            }catch(e:Exception){failure=e.message?:"Could not finalize video"}
            finally{
                playback?.close();playback=null
                runCatching{display?.release()};display=null
                runCatching{recorder?.release()};recorder=null;startedRecorder=false
                runCatching{projection?.stop()};projection=null
            }
            finishPerformance()
            if(saved)try{publish(checkNotNull(video),audio)}catch(e:Exception){
                if(audio!=null){
                    try{publish(checkNotNull(video),null);failure="Video saved without internal audio: "+(e.message?:"mux failed")}
                    catch(second:Exception){saved=false;failure=second.message?:"Could not save video"}
                }else{saved=false;failure=e.message?:"Could not save video"}
            }
            video?.delete();audio?.delete();video=null;audio=null
            main.post{
                if(failure!=null)message=failure!! else if(saved)message=listOf(message,"Saved to Movies/QTools").filter{it.isNotBlank()}.joinToString(" · ")
                accumulated=0;dimensions=""
                if(requestedOff)shutdown() else{phase="ready";foreground(false);refresh()}
            }
        }
    }
    private fun publish(v:File,a:File?){
        val values=ContentValues().apply{
            put(MediaStore.Video.Media.DISPLAY_NAME,"QTools_"+java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS",java.util.Locale.US).format(java.util.Date())+".mp4")
            put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");put(MediaStore.Video.Media.RELATIVE_PATH,PATH);put(MediaStore.Video.Media.IS_PENDING,1)
        }
        val uri=contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values)?:error("Cannot create video")
        try{
            if(a==null)contentResolver.openOutputStream(uri,"w")!!.use{out->v.inputStream().use{it.copyTo(out)}}
            else contentResolver.openFileDescriptor(uri,"rw")!!.use{fd->
                val mux=MediaMuxer(fd.fileDescriptor,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val extractors=listOf(MediaExtractor(),MediaExtractor())
                try{
                    val tracks=extractors.mapIndexed{i,x->
                        x.setDataSource(if(i==0)v.absolutePath else a.absolutePath)
                        val track=(0 until x.trackCount).first{x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(if(i==0) "video/" else "audio/")==true}
                        x.selectTrack(track);mux.addTrack(x.getTrackFormat(track))
                    }
                    mux.start();val data=java.nio.ByteBuffer.allocateDirect(16*1024*1024);val info=MediaCodec.BufferInfo()
                    while(true){
                        val i=extractors.indices.filter{extractors[it].sampleTime>=0}.minByOrNull{extractors[it].sampleTime}?:break
                        val x=extractors[i];data.clear();val count=x.readSampleData(data,0);if(count<0)break
                        info.set(0,count,x.sampleTime,if(x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC!=0)MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        mux.writeSampleData(tracks[i],data,info);x.advance()
                    }
                    mux.stop()
                }finally{extractors.forEach{it.release()};mux.release()}
            }
            check(contentResolver.update(uri,ContentValues().apply{put(MediaStore.Video.Media.IS_PENDING,0)},null,null)>0){"Video publication failed"}
        }catch(e:Exception){contentResolver.delete(uri,null,null);throw e}
    }
    private fun disable(){
        requestedOff=true
        if(phase in setOf("recording","paused","preparing"))stopCapture()
        else if(phase!="saving")shutdown()
    }
    private fun shutdown(){
        main.removeCallbacks(tick);bar?.let{runCatching{wm?.removeView(it)}};bar=null
        phase="off";config=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    override fun onConfigurationChanged(newConfig:Configuration){
        super.onConfigurationChanged(newConfig)
        val lp=layout?:return;val manager=wm?:return;val root=bar?:return
        val metrics=windowBounds(manager);lp.x=lp.x.coerceIn(0,(metrics.width()-root.width).coerceAtLeast(0));lp.y=lp.y.coerceIn(0,(metrics.height()-root.height).coerceAtLeast(0));runCatching{manager.updateViewLayout(root,lp)}
    }
    override fun onDestroy(){
        main.removeCallbacks(tick);bar?.let{runCatching{wm?.removeView(it)}}
        thermalListener?.let{getSystemService(PowerManager::class.java)?.removeThermalStatusListener(it)}
        if(phase!="off"){playback?.close();runCatching{projection?.stop()};runCatching{display?.release()};runCatching{recorder?.release()};video?.delete();audio?.delete()}
        phase="off";config=null;worker.shutdown();super.onDestroy()
    }
}
