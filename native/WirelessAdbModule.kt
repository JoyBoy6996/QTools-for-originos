package com.qtools.originos

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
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
    @ReactMethod fun openSettings(step:Int,promise:Promise)=main.post{
        try{
            val activity=checkNotNull(currentActivity){"Open QTools first"}
            require(step==1||step==2)
            val intents=if(step==1)listOf(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),Intent(Settings.ACTION_SETTINGS))
                else listOf(Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"),Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),Intent(Settings.ACTION_SETTINGS))
            var opened=false
            for(intent in intents)try{activity.startActivity(intent);opened=true;break}catch(_:Exception){}
            check(opened){"Open Android settings manually"}
            promise.resolve(true)
        }catch(e:Exception){promise.reject("WIRELESS_SETTINGS",e)}
    }.let{}
    @ReactMethod fun resetPairing(promise:Promise){
        try{
            check(!WirelessAdbPairingService.running){"Cancel pairing first"}
            WirelessAdbTransport.exclusive{WirelessAdbCredentials.reset(react)}
            promise.resolve(true)
        }catch(e:Exception){promise.reject("WIRELESS_RESET",e)}
    }
}
