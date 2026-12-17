package com.qtools.originos

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod

class WirelessAdbModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    private val main=Handler(Looper.getMainLooper())
    override fun getName()="QToolsWirelessAdb"
    @ReactMethod fun status(promise:Promise){
        try{promise.resolve(WirelessAdbPairingService.status(react).toString())}catch(e:Exception){promise.reject("WIRELESS_STATUS",e)}
    }
    @ReactMethod fun beginPairing(promise:Promise)=main.post{
        try{
            check(WirelessAdbTransport.supported()){"Wireless ADB requires Android 11+ and the owner profile"}
            check(currentActivity!=null&&react.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED){"Open QTools first"}
            check(WirelessAdbPairingService.notifications(react)){"Allow QTools notifications first"}
            WirelessAdbPairingService.markStarting()
            react.startForegroundService(Intent(react,WirelessAdbPairingService::class.java).setAction(WirelessAdbPairingService.BEGIN))
            promise.resolve(true)
        }catch(e:Exception){WirelessAdbPairingService.markStartFailed();promise.reject("WIRELESS_PAIR",e)}
    }.let{}
    @ReactMethod fun cancelPairing(promise:Promise)=main.post{
        try{react.stopService(Intent(react,WirelessAdbPairingService::class.java));WirelessAdbPairingService.markCancelled();promise.resolve(true)}catch(e:Exception){promise.reject("WIRELESS_CANCEL",e)}
    }.let{}
    @ReactMethod fun openSettings(step:Int,promise:Promise)=openSettingsInternal(step,false,promise)
    @ReactMethod fun openShutdownSettings(step:Int,promise:Promise)=openSettingsInternal(step,true,promise)
    private fun openSettingsInternal(step:Int,shutdown:Boolean,promise:Promise)=main.post{
        try{
            val activity=checkNotNull(currentActivity){"Open QTools first"}
            check(react.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED){"Open QTools first"}
            require(step in 1..3&&(!shutdown||step in 1..2))
            val target=WirelessAdbSettings.candidates(react,step,shutdown).firstOrNull{candidate->
                try{activity.startActivity(candidate.intent);true}catch(_:Exception){false}
            }?:error("Open Android Settings manually")
            Toast.makeText(react,target.instruction,Toast.LENGTH_LONG).show()
            promise.resolve(true)
        }catch(e:Exception){promise.reject("WIRELESS_SETTINGS",e)}
    }.let{}
    @ReactMethod fun resetPairing(promise:Promise){
        try{
            check(!WirelessAdbPairingService.running){"Cancel pairing first"}
            WirelessAdbTransport.exclusive(react){WirelessAdbCredentials.reset(react)}
            promise.resolve(true)
        }catch(e:Exception){promise.reject("WIRELESS_RESET",e)}
    }
}
