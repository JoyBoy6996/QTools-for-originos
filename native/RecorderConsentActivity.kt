package com.qtools.originos

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Only explicit floating Record presses enter the system approval flow. */
class RecorderConsentActivity:Activity(){
    private var launched=false
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    private var handoff=false
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if(savedInstanceState!=null){launched=true;return}
        val c=ScreenRecorderService.config
        if(ScreenRecorderService.phase!="consent"||c==null){finish();return}
        if(c.audio!="none"&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),102)
        else requestCapture()
    }
    private fun requestCapture(){
        launched=true
        try{startActivityForResult(checkNotNull(getSystemService(MediaProjectionManager::class.java)).createScreenCaptureIntent(),103)}
        catch(e:Exception){cancel();finish()}
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==102&&grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED)requestCapture()
        else{cancel();finish()}
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==103&&resultCode==RESULT_OK&&data!=null&&ScreenRecorderService.phase=="consent"){
            try{
                startForegroundService(Intent(this,ScreenRecorderService::class.java).setAction("approved").putExtra("approval",data))
                handoff=true
                // Keep the activity visible until the service has acquired its foreground type,
                // including while-in-use microphone authorization on Android 14+.
                main.postDelayed({if(!isFinishing)finish()},500)
                return
            }catch(e:Exception){cancel()}
        }else cancel()
        finish()
    }
    private fun cancel(){if(ScreenRecorderService.phase=="consent")startService(Intent(this,ScreenRecorderService::class.java).setAction("cancelConsent"))}
    override fun onDestroy(){main.removeCallbacksAndMessages(null);if(isFinishing&&!launched&&!handoff)cancel();super.onDestroy()}
}
