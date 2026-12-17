package com.qtools.originos
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings

/** Only exported system Settings destinations. No settings writes. */
internal object WirelessAdbSettings {
    data class Target(val intent:Intent,val instruction:String,val page:String)
    private fun resolve(c:Context,intent:Intent):Intent? {
        val ai=try{
            val component=intent.component
            if(component!=null)c.packageManager.getActivityInfo(component,0)
            else c.packageManager.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        }catch(_:Exception){null}?:return null
        if(!ai.exported||!ai.enabled||!ai.applicationInfo.enabled)return null
        if(ai.permission!=null&&c.checkSelfPermission(ai.permission)!=PackageManager.PERMISSION_GRANTED)return null
        if((ai.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0)return null
        if(ai.name.contains("DevelopmentSettingsDisabled",ignoreCase=true))return null
        return Intent(intent).setComponent(ComponentName(ai.packageName,ai.name))
    }
    private fun developer(c:Context)=resolve(c,Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    private fun wirelessPage(name:String):Boolean{
        // Class or alias name must actually describe the wireless debugging page,
        // not a tile, pairing dialog, or OEM Developer Options redirect.
        val simple=name.substringAfterLast('.').substringAfterLast('$').lowercase()
        return simple in setOf("wirelessdebuggingactivity","wirelessdebuggingsettingsactivity",
            "adbwirelesssettingsactivity","wirelessadbsettingsactivity","adbwirelessdebuggingactivity",
            "wirelessdebuggingdashboardactivity","wirelessadbactivity","adbwirelessactivity",
            "wirelessdebugging","adbwirelesssettings")
    }
    private fun directWireless(c:Context,dev:Intent?):List<Intent>{
        val packages=listOfNotNull(dev?.component?.packageName,"com.android.settings").distinct()
        val results=mutableListOf<Intent>()
        // User verified this exact OriginOS fragment using shell on iQOO.
        // Normal application callers must still pass the exported/permission checks.
        val vivo=listOf(Build.MANUFACTURER,Build.BRAND).any{
            it.contains("vivo",ignoreCase=true)||it.contains("iqoo",ignoreCase=true)
        }
        if(vivo){
            val origin=Intent().setComponent(ComponentName("com.android.settings","com.vivo.settings.VivoSubSettings"))
                .putExtra(":settings:show_fragment","com.android.settings.development.AdbWirelessDebuggingFragment")
            resolve(c,origin)?.let{results.add(it)}
        }
        for(pkg in packages){
            val direct=resolve(c,Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS").setPackage(pkg))
            if(direct!=null&&direct.component?.className?.let{wirelessPage(it)}==true)results.add(direct)
            // Some OEM Settings builds provide an exported explicit activity but
            // no public intent filter. Discover it rather than assuming a class exists.
            val activities=try{c.packageManager.getPackageInfo(pkg,PackageManager.GET_ACTIVITIES).activities.orEmpty()}
                catch(_:Exception){emptyArray<ActivityInfo>()}
            for(ai in activities){
                if(wirelessPage(ai.name)){
                    resolve(c,Intent().setComponent(ComponentName(pkg,ai.name)))?.let{results.add(it)}
                }
            }
        }
        return results.distinctBy{it.component}
    }
    fun developerPage(c:Context)=if(developer(c)!=null)"developer" else "deviceInfo"
    fun candidates(c:Context,step:Int,shutdown:Boolean=false):List<Target>{
        require(step in 1..3&&(!shutdown||step in 1..2))
        val unlock="Please enable Developer Options by tapping Build Number 7 times."
        val debugging=if(shutdown)"Turn off Wireless Debugging, then return to QTools." else if(WirelessAdbTransport.debugging(c))"Tap Pair device with pairing code." else "Please enable Wireless Debugging."
        val dev=developer(c)
        val info=resolve(c,Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
        val general=resolve(c,Intent(Settings.ACTION_SETTINGS))
        fun target(intent:Intent?,text:String,page:String)=intent?.let{Target(it,text,page)}
        if(step==3)return listOfNotNull(target(info,unlock,"deviceInfo"),target(general,"Open Device Info and tap Build Number 7 times.","settings"))
        if(step==1){
            if(shutdown)return listOfNotNull(target(dev,"Turn off Developer Options, then return to QTools.","developer"),
                target(general,"Open Developer Options and turn them off, then return to QTools.","settings"))
            return listOfNotNull(target(dev,"Please enable Developer Options.","developer"),target(info,unlock,"deviceInfo"),target(general,"Open Device Info and tap Build Number 7 times.","settings"))
        }
        val direct=directWireless(c,dev).map{Target(it,debugging,"wireless")}
        val highlighted=Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply{
            putExtra(":settings:fragment_args_key","toggle_adb_wireless")
            putExtra(":settings:show_fragment_args",Bundle().apply{putString(":settings:fragment_args_key","toggle_adb_wireless")})
        }
        // AOSP exposes Developer Options, not a universally exported wireless
        // subpage. Never label a generic/tile route as the direct wireless page.
        val fallback="Direct Wireless Debugging page unavailable. Tap Wireless Debugging in Developer Options. "+debugging
        return direct+listOfNotNull(target(resolve(c,highlighted),fallback,"developer"),
            target(dev,fallback,"developer"),target(general,"Open Developer Options, then Wireless Debugging. "+debugging,"settings"))
    }
    fun notificationIntent(c:Context,step:Int):Intent = candidates(c,step).firstOrNull()?.intent
        ?: Intent(Settings.ACTION_SETTINGS).setPackage("com.android.settings")
}
