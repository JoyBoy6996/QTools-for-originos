package com.qtools.originos
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings

/** Only exported system Settings destinations. No settings writes. */
internal object WirelessAdbSettings {
    data class Target(val intent:Intent,val instruction:String,val page:String)
    private fun resolve(c:Context,intent:Intent):Intent? {
        val ai=try{c.packageManager.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo}catch(_:Exception){null}?:return null
        if(!ai.exported||!ai.enabled||!ai.applicationInfo.enabled)return null
        if((ai.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0)return null
        if(ai.name.contains("DevelopmentSettingsDisabled",ignoreCase=true))return null
        return Intent(intent).setComponent(ComponentName(ai.packageName,ai.name))
    }
    private fun developer(c:Context)=resolve(c,Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    fun developerPage(c:Context)=if(developer(c)!=null)"developer" else "deviceInfo"
    fun candidates(c:Context,step:Int):List<Target>{
        require(step in 1..3)
        val unlock="Please enable Developer Options by tapping Build Number 7 times."
        val debugging=if(WirelessAdbTransport.debugging(c))"Tap Pair device with pairing code." else "Please enable Wireless Debugging."
        val dev=developer(c)
        val info=resolve(c,Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
        val general=resolve(c,Intent(Settings.ACTION_SETTINGS))
        fun target(intent:Intent?,text:String,page:String)=intent?.let{Target(it,text,page)}
        if(step==3)return listOfNotNull(target(info,unlock,"deviceInfo"),target(general,"Open Device Info and tap Build Number 7 times.","settings"))
        if(step==1)return listOfNotNull(target(dev,"Please enable Developer Options.","developer"),target(info,unlock,"deviceInfo"),target(general,"Open Device Info and tap Build Number 7 times.","settings"))
        val direct=resolve(c,Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"))
        val tile=resolve(c,Intent("android.service.quicksettings.action.QS_TILE_PREFERENCES").setPackage("com.android.settings")
            .putExtra(Intent.EXTRA_COMPONENT_NAME,ComponentName("com.android.settings","com.android.settings.development.qstile.DevelopmentTiles\$WirelessDebugging")))
        val highlighted=Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply{
            putExtra(":settings:show_fragment_args",Bundle().apply{putString(":settings:fragment_args_key","toggle_adb_wireless")})
        }
        return listOfNotNull(target(direct,debugging,"wireless"),target(tile,debugging,"wireless"),
            target(resolve(c,highlighted),"Open Wireless Debugging in Developer Options. "+debugging,"developer"),
            target(dev,"Open Wireless Debugging in Developer Options. "+debugging,"developer"),
            target(general,"Open Developer Options, then Wireless Debugging.","settings"))
    }
    fun notificationIntent(c:Context,step:Int):Intent = candidates(c,step).firstOrNull()?.intent
        ?: Intent(Settings.ACTION_SETTINGS).setPackage("com.android.settings")
}
