package com.qtools.originos

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal object ToolInstaller{
    @Synchronized fun status(c:Context):String{
        val o=JSONObject(ToolInstallReceiver.prefs(c).getString(ToolInstallReceiver.KEY,"{}")?:"{}")
        if(o.optString("state") in setOf("submitted","confirmation")&&System.currentTimeMillis()-o.optLong("at",0)>900000){
            val session=o.optInt("session",-1)
            if(session>=0)try{c.packageManager.packageInstaller.abandonSession(session)}catch(_:Exception){}
            o.put("state","failed").put("message","Installation expired; verify app state before retrying")
            ToolInstallReceiver.pending=null;ToolInstallReceiver.prefs(c).edit().putString(ToolInstallReceiver.KEY,o.toString()).commit()
        }
        return o.toString()
    }
    @Synchronized fun confirmation(c:Context,expectedId:String?=null):Intent{
        val record=JSONObject(status(c))
        require(expectedId==null||record.optString("id")==expectedId){"Installation request changed"}
        check(record.optString("state")=="confirmation"){"No pending Android confirmation"}
        return ToolInstallReceiver.pending?:error("Installer confirmation unavailable; cancel and retry")
    }
    @Synchronized fun cancel(c:Context,expectedId:String?=null):String{
        val record=JSONObject(status(c))
        require(expectedId==null||record.optString("id")==expectedId){"Installation request changed"}
        val session=record.optInt("session",-1)
        if(session>=0&&record.optString("state") in setOf("submitted","confirmation")){
            c.packageManager.packageInstaller.abandonSession(session)
            ToolInstallReceiver.pending=null
            record.put("state","failed").put("message","Installation cancelled; refresh to confirm")
            ToolInstallReceiver.prefs(c).edit().putString(ToolInstallReceiver.KEY,record.toString()).commit()
        }
        return record.toString()
    }
    @Synchronized fun install(c:Context,uris:List<Uri>):String{
        require(uris.size in 1..128&&uris.distinct().size==uris.size&&uris.all{it.scheme=="content"}){"Select APK files from the Android picker"}
        check(c.packageManager.canRequestPackageInstalls()){"Allow QTools to install unknown apps in Android settings first"}
        val previous=JSONObject(status(c))
        check(previous.optString("state") !in setOf("submitted","confirmation")){"An installation is still pending"}
        val dir=File(c.cacheDir,"tool_install_"+UUID.randomUUID());check(dir.mkdirs())
        val installer=c.packageManager.packageInstaller;var sessionId=-1;var submitted=false
        try{
            val files=mutableListOf<File>();var total=0L
            for((i,uri) in uris.withIndex()){
                val file=File(dir,"part_"+i+".apk")
                c.contentResolver.openInputStream(uri)?.use{src->file.outputStream().use{dest->
                    val b=ByteArray(65536);while(true){val n=src.read(b);if(n<0)break;total+=n;require(total<=4L*1024*1024*1024){"Selected APKs exceed 4.29 GB limit"};dest.write(b,0,n)}
                }}?:error("Selected file unavailable")
                require(file.length()>0){"Empty APK"};files.add(file)
            }
            // PackageInstaller independently validates split identity, signatures and completeness.
            val infos=files.mapNotNull{c.packageManager.getPackageArchiveInfo(it.absolutePath,0)}
            val info=infos.firstOrNull()?:error("Select the base APK along with all required split APKs")
            require(infos.all{it.packageName==info.packageName&&it.longVersionCode==info.longVersionCode}){"Selected APKs belong to different packages or versions"}
            val pkg=info.packageName
            require(PackagePolicy.validPackage.matches(pkg)&&pkg!=c.packageName&&!PackagePolicy.inherentlyProtected(pkg)){"Protected package cannot be installed through this tool"}
            val existing=try{c.packageManager.getApplicationInfo(pkg,PackageManager.MATCH_UNINSTALLED_PACKAGES)}catch(_:PackageManager.NameNotFoundException){null}
            require(existing==null||(existing.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP or ApplicationInfo.FLAG_PERSISTENT))==0){"System package updates are restricted"}
            val params=PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(pkg);params.setSize(total)
            if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            sessionId=installer.createSession(params)
            val id=UUID.randomUUID().toString()
            val intent=Intent(c,ToolInstallReceiver::class.java).setAction(ToolInstallReceiver.ACTION).putExtra("requestId",id).setData(Uri.parse("qtools-install://"+id))
            val pending=PendingIntent.getBroadcast(c,sessionId,intent,PendingIntent.FLAG_UPDATE_CURRENT or (if(Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else 0))
            val record=JSONObject().put("id",id).put("package",pkg).put("versionCode",info.longVersionCode).put("at",System.currentTimeMillis()).put("session",sessionId).put("state","submitted").put("message","Awaiting Android installer")
            installer.openSession(sessionId).use{session->
                for((i,file) in files.withIndex())session.openWrite("part_"+i+".apk",0,file.length()).use{out->file.inputStream().use{it.copyTo(out)};session.fsync(out)}
                check(ToolInstallReceiver.prefs(c).edit().putString(ToolInstallReceiver.KEY,record.toString()).commit()){"Unable to record installation request"}
                session.commit(pending.intentSender);submitted=true
            }
            return record.toString()
        }finally{
            if(!submitted&&sessionId>=0)try{installer.abandonSession(sessionId)}catch(_:Exception){}
            if(!submitted&&sessionId>=0)ToolInstallReceiver.prefs(c).edit().remove(ToolInstallReceiver.KEY).apply()
            dir.deleteRecursively()
        }
    }
}
