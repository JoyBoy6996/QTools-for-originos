package com.qtools.originos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import org.json.JSONObject

/** Explicit, non-exported PackageInstaller result receiver. User confirmation remains Android-owned. */
class ToolInstallReceiver:BroadcastReceiver(){
    companion object{
        const val ACTION="com.qtools.originos.INSTALL_RESULT"
        const val KEY="tool_install_result"
        @Volatile internal var pending:Intent?=null
        internal fun prefs(c:Context)=c.getSharedPreferences("qtools_tools",Context.MODE_PRIVATE)
    }
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action!=ACTION)return
        val current=try{JSONObject(prefs(context).getString(KEY,"{}")?:"{}")}catch(_:Exception){return}
        val id=intent.getStringExtra("requestId")?:return
        if(current.optString("id")!=id||current.optString("state") in setOf("installed","failed"))return
        val status=intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE)
        val result=JSONObject(current.toString()).put("status",status)
        if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
            @Suppress("DEPRECATION")
            val confirmation=intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            pending=confirmation
            result.put("state",if(confirmation!=null)"confirmation"else "failed").put("message",if(confirmation!=null)"Android installation confirmation required"else "Confirmation unavailable")
        }else{
            pending=null
            val expected=current.optString("package")
            val reported=intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)?:expected
            val verified=try{val p=context.packageManager.getPackageInfo(expected,0);p.packageName==expected&&p.longVersionCode==current.optLong("versionCode")}catch(_:Exception){false}
            val ok=status==PackageInstaller.STATUS_SUCCESS&&reported==expected&&verified
            result.put("state",if(ok)"installed"else "failed").put("message",if(ok)"Installed package and version verified"else if(status==PackageInstaller.STATUS_SUCCESS)"Installation result could not be verified"else intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?:"Installation failed or cancelled")
        }
        val saved=prefs(context).edit().putString(KEY,result.toString()).commit()
        if(saved&&status!=PackageInstaller.STATUS_PENDING_USER_ACTION)try{
            ToolHistory.append(context,result.optString("package"),"install",android.os.Process.myUid()/100000,JSONObject().put("ok",result.optString("state")=="installed").put("verified",result.optString("state")=="installed").put("message",result.optString("message")))
        }catch(_:Exception){}
    }
}
