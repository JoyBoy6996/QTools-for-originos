package com.qtools.originos

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Shizuku v13 Context constructor. All destructive actions are structured and guarded here. */
class PackageService private constructor(private val context:Context,private val standalone:Boolean):IPackageService.Stub(){
    constructor(context:Context):this(context,false)
    companion object {
        internal fun forDaemon(context:Context)=PackageService(context,true)
    }
    private val runner=DumpRunner(20000,4_000_000)
    private val user=context.applicationInfo.uid/100000
    private val pm=context.packageManager
    private val base by lazy {PackagePolicy.checkDatabase(context.assets.open("uad/uad_lists.json").bufferedReader().use{it.readText()})}
    private val baseRevision by lazy {context.assets.open("uad/revision.txt").bufferedReader().use{it.readText().trim()}}
    private var updated:JSONObject?=null
    private var revision=""
    private var reverse:Map<String,Set<String>>?=null
    private fun db()=updated?:base
    private fun guard(target:Int=user){
        check(Process.myUid()==2000){"Start Shizuku using wireless debugging (shell UID 2000)"}
        if(!standalone)check(Binder.getCallingUid()==context.applicationInfo.uid){"Unauthorized caller"}
        else {
            check(user==0&&runner.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Android owner profile must be active"}
        }
        require(target==user){"Only QTools' Android user is supported"}
    }
    private fun validatePackage(p:String){require(p.length<=300&&PackagePolicy.validPackage.matches(p)){"Invalid package ID"}}
    private fun command(vararg args:String)=runner.run(listOf("/system/bin/pm")+args)
    private fun packages(vararg flags:String):Set<String>{
        val raw=command("list","packages","--user",user.toString(),*flags)
        check(raw.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.all{it.startsWith("package:")}){"Unexpected package-manager response"}
        val set=raw.lineSequence().map{it.trim()}.filter{it.startsWith("package:")}.map{it.removePrefix("package:").substringBefore(' ')}.filter{PackagePolicy.validPackage.matches(it)}.toSet()
        check(set.isNotEmpty()||flags.any{it=="-d"}){"Package enumeration unavailable"}
        return set
    }
    private fun installed()=packages()
    private fun systems()=packages("-s","-u")
    private fun disabled()=packages("-d")
    private fun appInfo(p:String)=try{pm.getApplicationInfo(p,PackageManager.MATCH_UNINSTALLED_PACKAGES)}catch(_:Exception){null}
    private fun uidMap():Map<String,Int>{
        val out=mutableMapOf<String,Int>()
        for(line in command("list","packages","-U","--user",user.toString()).lineSequence()){
            val m=Regex("^package:([^ ]+) uid:(\\d+)$").matchEntire(line.trim())?:continue
            out[m.groupValues[1]]=m.groupValues[2].toIntOrNull()?:-1
        }
        check(out.isNotEmpty()){"Unable to verify package UIDs"};return out
    }
    /** Conservative: protect default handlers and all active admin/accessibility/IME packages. */
    private fun activeProtection():Set<String>{
        val out=linkedSetOf(context.packageName,"com.qtools"+".originos","moe.shizuku.privileged.api")
        val intents=listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO,android.net.Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://example.invalid")),
            Intent("android.settings.SETTINGS"),
            Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse("content://com.android.externalstorage.documents/example.apk"),"application/vnd.android.package-archive")
        )
        // A missing default is not a permission grant. If a protection query throws, operations fail closed.
        for(i in intents){
            val a=pm.resolveActivity(i,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            if(a!=null)out.add(a.packageName)
            if(i.hasCategory(Intent.CATEGORY_HOME)||i.action==Intent.ACTION_DIAL||i.action=="android.settings.SETTINGS"||i.type=="application/vnd.android.package-archive"){
                for(r in pm.queryIntentActivities(i,PackageManager.MATCH_DEFAULT_ONLY))r.activityInfo?.packageName?.let{out.add(it)}
            }
        }
        val roles=runner.run(listOf("/system/bin/dumpsys","role"))
        check(roles.isNotBlank()&&!roles.contains("Permission Denial",true)){"Unable to verify active roles"}
        for(m in Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+").findAll(roles))out.add(m.value)
        val settings=listOf("always_on_vpn_app","default_input_method","enabled_input_methods","enabled_accessibility_services","assistant","voice_interaction_service","enabled_notification_listeners","autofill_service")
        for(k in settings){
            val value=runner.run(listOf("/system/bin/settings","--user",user.toString(),"get","secure",k))
            check(!value.contains("Permission denial",true)&&!value.contains("SecurityException",true)){"Unable to verify active settings"}
            for(token in value.trim().split(':',';')){
                val p=token.substringBefore('/').trim()
                if(PackagePolicy.validPackage.matches(p)&&p.contains('.'))out.add(p)
            }
        }
        // dumpsys is used rather than assuming no admins when a context API is restricted.
        val admin=runner.run(listOf("/system/bin/dumpsys","device_policy"))
        check(admin.isNotBlank()&&!admin.contains("Permission Denial",true)){"Unable to verify device administration"}
        for(m in Regex("([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/[A-Za-z0-9_.$]+").findAll(admin))out.add(m.groupValues[1])
        return out
    }
    private fun isProtected(p:String,info:ApplicationInfo?,uids:Map<String,Int>,active:Set<String>)=
        PackagePolicy.inherentlyProtected(p)||p in active||info==null||uids[p]==null||(uids[p]?.let{it>=0&&it%100000<10000}==true)||
            (info!=null&&(info.flags and ApplicationInfo.FLAG_PERSISTENT)!=0)
    private fun dependencies(p:String,installed:Set<String>):Set<String>{
        val map=reverse?:PackagePolicy.reverse(db()).also{reverse=it}
        return (map[p]?:emptySet()).filter{it in installed&&it!=p}.toSet()
    }
    private fun classify(p:String,system:Boolean,info:ApplicationInfo?,uids:Map<String,Int>,active:Set<String>)=
        PackagePolicy.risk(p,system,isProtected(p,info,uids,active),db().optJSONObject(p)?.optString("removal"))
    private fun entry(p:String,system:Boolean,installed:Boolean,enabled:Boolean,info:ApplicationInfo?,uids:Map<String,Int>,active:Set<String>):JSONObject{
        return JSONObject().put("pkg",p).put("system",system).put("installed",installed).put("enabled",enabled)
            .put("risk",classify(p,system,info,uids,active)).put("upstreamRisk",db().optJSONObject(p)?.optString("removal")?:JSONObject.NULL)
    }
    /** Reuse existing role, administrator, system and dependency protections for targeted RAM cleaning. */
    @Synchronized internal fun ramEligible():Map<String,Int>{
        guard(0)
        val all=installed();val sys=systems();val off=disabled();val uids=uidMap()
        check(all.all{it in uids}){"Incomplete package UID inventory"}
        val active=activeProtection()
        val counts=uids.values.groupingBy{it}.eachCount()
        return all.asSequence().filter{it !in sys&&it !in off}.mapNotNull{p->
            val info=appInfo(p)?:return@mapNotNull null
            val uid=uids[p]?:return@mapNotNull null
            if(uid !in 10000..19999||counts[uid]!=1||info.uid!=uid||!info.enabled||
                (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0||
                isProtected(p,info,uids,active)||classify(p,false,info,uids,active) !in setOf("Recommended","Unclassified")||
                dependencies(p,all).isNotEmpty())null else p to uid
        }.toMap()
    }
    @Synchronized override fun inventory(user:Int):String{
        guard(user);val all=installed();val sys=systems();val off=disabled()
        val active=try{activeProtection()}catch(_:Exception){all+sys};val uids=uidMap()
        // A Binder transaction has a bounded payload. Return only compact identity/state fields.
        val rows=JSONArray()
        for(p in (all+sys).sorted())rows.put(entry(p,p in sys,p in all,p in all&&p !in off,appInfo(p),uids,active))
        val result=JSONObject().put("user",user).put("uid",Process.myUid()).put("revision",revision.ifEmpty{baseRevision}).put("count",db().length()).put("rows",rows).toString()
        check(result.toByteArray().size<800000){"Package list exceeds safe Binder size"};return result
    }
    @Synchronized override fun inspect(pkg:String,user:Int):String{
        guard(user);validatePackage(pkg);val all=installed();val sys=systems();require(pkg in all||pkg in sys){"Package unavailable"}
        val info=appInfo(pkg);val out=entry(pkg,pkg in sys,pkg in all,pkg in all&&pkg !in disabled(),info,uidMap(),try{activeProtection()}catch(_:Exception){all+sys})
        val record=db().optJSONObject(pkg)
        out.put("description",record?.optString("description")?:JSONObject.NULL)
        out.put("dependencies",record?.optJSONArray("dependencies")?:JSONArray())
        out.put("neededBy",JSONArray(dependencies(pkg,all).toList().sorted()))
        if(pkg in all && info != null && android.os.Build.VERSION.SDK_INT >= 26){
            val identity=Binder.clearCallingIdentity()
            try{
                val shellContext=context.createPackageContext("com.android.shell",0)
                val manager=shellContext.getSystemService(android.app.usage.StorageStatsManager::class.java)?:error("Storage service unavailable")
                val stats=manager.queryStatsForPackage(info.storageUuid,pkg,android.os.UserHandle.getUserHandleForUid(user*100000))
                out.put("storage",JSONObject().put("appBytes",stats.appBytes).put("dataBytes",stats.dataBytes).put("cacheBytes",stats.cacheBytes))
                out.put("storageSource",if(standalone)"QTools Daemon" else "Shizuku")
            }catch(e:Exception){out.put("storageError",(if(standalone)"QTools Daemon" else "Shizuku")+": "+e.javaClass.simpleName)}
            finally{Binder.restoreCallingIdentity(identity)}
        }
        return out.toString()
    }
    @Synchronized override fun change(pkg:String,user:Int,action:String,acknowledgedRisk:String):String{
        guard(user);validatePackage(pkg)
        val all=installed();val sys=systems();val off=disabled();val info=appInfo(pkg)
        val uids=uidMap();val active=try{activeProtection()}catch(_:Exception){all+sys}
        val system=pkg in sys||(info!=null&&(info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)
        val risk=classify(pkg,system,info,uids,active)
        val before=entry(pkg,system,pkg in all,pkg in all&&pkg !in off,info,uids,active)
        val denied=PackagePolicy.denied(action,risk,system,pkg in all,pkg in all&&pkg !in off,dependencies(pkg,all),acknowledgedRisk)
        if(denied!=null)return JSONObject().put("ok",false).put("message",denied).put("before",before).toString()
        try{
            val raw=when(action){
                "disable"->command("disable-user","--user",user.toString(),pkg)
                "enable"->command("enable","--user",user.toString(),pkg)
                "uninstall"->command("uninstall","--user",user.toString(),pkg)
                "restore"->command("install-existing","--user",user.toString(),pkg)
                "clearData"->command("clear","--user",user.toString(),pkg)
                "forceStop"->runner.run(listOf("/system/bin/am","force-stop","--user",user.toString(),pkg))
                else->error("Unsupported operation")
            }
            val afterAll=installed();val afterOff=disabled()
            val ok=when(action){
                "disable"->pkg in afterAll&&pkg in afterOff
                "enable"->pkg in afterAll&&pkg !in afterOff
                "uninstall"->pkg !in afterAll
                "restore"->pkg in afterAll
                "clearData"->raw.trim().equals("Success",true)
                // Force stop has no reliable lasting process-state guarantee; report command acceptance only.
                "forceStop"->true
                else->false
            }
            val after=entry(pkg,system,pkg in afterAll,pkg in afterAll&&pkg !in afterOff,appInfo(pkg),try{uidMap()}catch(_:Exception){emptyMap()},try{activeProtection()}catch(_:Exception){afterAll+sys})
            return JSONObject().put("ok",ok).put("verified",ok&&action!="forceStop"&&action!="clearData").put("before",before).put("after",after)
                .put("message",if(!ok)"Result not verified"else if(action=="forceStop")"Force-stop command accepted; process may restart"else if(action=="clearData")"Package manager reported data cleared"else "Package state verified").toString()
        }catch(e:Exception){return JSONObject().put("ok",false).put("message",e.message?.take(500)?:"Operation failed; refresh to verify current state").put("before",before).toString()}
    }
    private fun paths(p:String):List<File>{
        validatePackage(p);require(p in installed()){"App is not installed"}
        val files=command("path","--user",user.toString(),p).lineSequence().map{it.trim()}.filter{it.startsWith("package:")}
            .map{File(it.removePrefix("package:"))}.toList()
        require(files.isNotEmpty()&&files.size<=128&&files.map{it.name}.distinct().size==files.size){"APK paths unavailable"}
        require(files.all{it.isAbsolute&&it.name.endsWith(".apk")&&it.isFile&&it.canRead()&&it.length()>0}){"One or more installed APK parts are inaccessible"}
        return files
    }
    @Synchronized override fun apkParts(pkg:String,user:Int):String{
        guard(user);return JSONArray(paths(pkg).mapIndexed{i,f->JSONObject().put("index",i).put("name",f.name).put("bytes",f.length())}).toString()
    }
    @Synchronized override fun copyApk(pkg:String,user:Int,part:Int,output:ParcelFileDescriptor):String{
        guard(user)
        return ParcelFileDescriptor.AutoCloseOutputStream(output).use{dest->
            val f=paths(pkg).getOrNull(part)?:error("APK part unavailable")
            val expected=f.length();val digest=MessageDigest.getInstance("SHA-256");var count=0L
            f.inputStream().use{src->val buf=ByteArray(65536);while(true){val n=src.read(buf);if(n<0)break;dest.write(buf,0,n);digest.update(buf,0,n);count+=n}}
            check(count==expected){"APK changed during backup"}
            JSONObject().put("name",f.name).put("bytes",count).put("sha256",digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}).toString()
        }
    }
    @Synchronized override fun loadDatabase(source:ParcelFileDescriptor,revision:String):String{
        guard();require(Regex("[a-f0-9]{40}").matches(revision))
        val raw=ParcelFileDescriptor.AutoCloseInputStream(source).bufferedReader().use{r->
            val b=StringBuilder();val c=CharArray(8192);while(true){val n=r.read(c);if(n<0)break;require(b.length+n<=4_000_000);b.append(c,0,n)};b.toString()}
        return loadRawDatabase(raw,revision)
    }
    @Synchronized internal fun loadRawDatabase(raw:String,revision:String):String {
        guard();require(Regex("[a-f0-9]{40}").matches(revision))
        val candidate=PackagePolicy.checkDatabase(raw)
        val merged=PackagePolicy.merged(base,candidate)
        updated=merged;this.revision=revision;reverse=null
        return JSONObject().put("revision",revision).put("count",db().length()).toString()
    }
    @Synchronized internal fun databaseRevision():String{guard();return revision}
    @Synchronized internal fun readApkChunk(pkg:String,user:Int,part:Int,offset:Long):String{
        guard(user);val f=paths(pkg).getOrNull(part)?:error("APK part unavailable")
        val size=f.length();val modified=f.lastModified()
        require(offset in 0..size){"Invalid APK offset"}
        val bytes=ByteArray(minOf(1048576L,size-offset).toInt())
        java.io.RandomAccessFile(f,"r").use{it.seek(offset);it.readFully(bytes)}
        check(f.length()==size&&f.lastModified()==modified){"APK changed during backup"}
        return JSONObject().put("name",f.name).put("bytes",size).put("modified",modified)
            .put("offset",offset).put("data",android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)).toString()
    }
    internal fun closeForDaemon(){runner.close()}
    override fun destroy(){runner.close();kotlin.system.exitProcess(0)}
}
