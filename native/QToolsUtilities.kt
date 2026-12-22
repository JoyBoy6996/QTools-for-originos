package com.qtools.originos

import android.app.Activity
import android.app.usage.StorageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.Settings
import com.facebook.react.modules.core.DeviceEventManagerModule
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.LifecycleEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/** Separate module and workers; never block the FPS checkpoint/metrics workers. */
class QToolsUtilities(private val context:ReactApplicationContext):ReactContextBaseJavaModule(context){
    override fun getName()="QToolsUtilities"
    private val main=Handler(Looper.getMainLooper())
    private val packageWorker=Executors.newSingleThreadExecutor()
    private val shellWorker=Executors.newSingleThreadExecutor()
    private val storageWorker=Executors.newSingleThreadExecutor()
    private val packages=ToolsAccess(context,PackageService::class.java,"package_tools"){IPackageService.Stub.asInterface(it)}
    private val shell=ToolsAccess(context,ShellService::class.java,"shell_tools"){IShellService.Stub.asInterface(it)}
    private val user=Process.myUid()/100000
    private val pm=context.packageManager
    private val prefs=context.getSharedPreferences("qtools_tools",android.content.Context.MODE_PRIVATE)
    private val storage=ToolStorage(context)
    private var configuredBinder:android.os.IBinder?=null
    private var configuredRevision:String?=null
    @Volatile private var closed=false
    private var installRequest:Promise?=null
    private val installCode=0x5151
    private var shellId:String?=null
    private var shellDomain:Boolean?=null
    private val shellGeneration=java.util.concurrent.atomic.AtomicLong()
    private val activityEvents=object:BaseActivityEventListener(){
        override fun onActivityResult(activity:Activity,requestCode:Int,resultCode:Int,data:Intent?){
            if(requestCode!=installCode)return
            val p=installRequest?:return;installRequest=null
            if(resultCode!=Activity.RESULT_OK){p.resolve(null);return}
            val uris=mutableListOf<Uri>()
            val clip=data?.clipData
            if(clip!=null)for(i in 0 until clip.itemCount)clip.getItemAt(i).uri?.let{uris.add(it)}
            else data?.data?.let{uris.add(it)}
            submit(storageWorker,p){ToolInstaller.install(context,uris)}
        }
    }
    private var watching=false
    private val changes=object:BroadcastReceiver(){
        override fun onReceive(c:Context,intent:Intent){
            try{context.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java).emit("qtools.packagesChanged",null)}catch(_:Exception){}
        }
    }
    @ReactMethod fun watchPackages(enabled:Boolean){
        main.post{
            if(enabled&&!watching&&!closed){
                val filter=IntentFilter().apply{addAction(Intent.ACTION_PACKAGE_ADDED);addAction(Intent.ACTION_PACKAGE_REMOVED);addAction(Intent.ACTION_PACKAGE_CHANGED);addDataScheme("package")}
                try{androidx.core.content.ContextCompat.registerReceiver(context,changes,filter,androidx.core.content.ContextCompat.RECEIVER_EXPORTED);watching=true}catch(_:Exception){}
            }else if(!enabled&&watching){try{context.unregisterReceiver(changes)}catch(_:Exception){};watching=false}
        }
    }
    private val lifecycle=object:LifecycleEventListener{
        override fun onHostResume(){}
        override fun onHostPause(){releaseShellInternal()}
        override fun onHostDestroy(){releaseShellInternal()}
    }
    override fun initialize(){super.initialize();context.addActivityEventListener(activityEvents);context.addLifecycleEventListener(lifecycle)}
    private fun submit(worker:java.util.concurrent.ExecutorService,p:Promise,work:()->Any?){
        if(closed){p.reject("CLOSED","QTools closed");return}
        try{worker.execute{try{p.resolve(work())}catch(e:Exception){p.reject("TOOLS",e.message?:e.javaClass.simpleName,e)}}}
        catch(e:Exception){p.reject("TOOLS",e)}
    }
    private fun packageService():IPackageService{
        var s=packages.get();var rev=UadUpdate.revision(context)
        if(configuredBinder!=s.asBinder()||configuredRevision!=rev){
            if(rev!=null){
                val candidate=rev
                try{
                    val file=UadUpdate.file(context,candidate)
                    require(file.isFile&&file.length() in 100..4_000_000)
                    ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{s.loadDatabase(it,candidate)}
                }catch(_:Exception){
                    // Invalid local update must never leave operations without the bundled baseline.
                    UadUpdate.prefs(context).edit().remove("uadRevision").commit()
                    packages.disconnect();s=packages.get();rev=null
                }
            }
            configuredBinder=s.asBinder();configuredRevision=rev
        }
        return s
    }
    private fun daemonPackages():DaemonPackageProxy{
        val s=DaemonPackageProxy(DaemonClient(context))
        val revision=UadUpdate.revision(context)
        val current=s.databaseRevision()
        check(revision!=null||current.isEmpty()){"Daemon database differs from local state; update the database again or restart the daemon"}
        if(revision!=null&&current!=revision){
            val file=UadUpdate.file(context,revision)
            require(file.isFile&&file.length() in 100..4_000_000){"Saved UAD update unavailable; update the database again"}
            ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{s.loadDatabase(it,revision)}
        }
        return s
    }
    private fun packageCall(p:Promise,work:(IPackageService)->Any?)=submit(packageWorker,p){
        DaemonProvider.beginGame()
        try{
            val s=if(DaemonProvider.selected(context))daemonPackages() else packageService()
            work(s)
        }finally{packages.idleAfter();DaemonProvider.endGame()}
    }
    private fun localInfo(pkg:String,permissions:Boolean=false):PackageInfo?=try{
        pm.getPackageInfo(pkg,PackageManager.MATCH_UNINSTALLED_PACKAGES or (if(permissions)PackageManager.GET_PERMISSIONS else 0))
    }catch(_:Exception){null}
    private fun version(p:PackageInfo)=if(Build.VERSION.SDK_INT>=28)p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
    private fun apkFiles(a:ApplicationInfo):List<File>?{
        val base=a.sourceDir?:return null
        val files=(listOf(base)+(a.splitSourceDirs?.toList()?:emptyList())).distinct().map{File(it)}
        return files.takeIf{it.isNotEmpty()&&it.all{f->f.isFile&&f.length()>0}}
    }
    private fun metadata(row:JSONObject,detail:Boolean):JSONObject{
        val pkg=row.getString("pkg");val info=localInfo(pkg,detail);val a=info?.applicationInfo
        row.put("label",try{if(a!=null)pm.getApplicationLabel(a).toString()else pkg}catch(_:Exception){pkg})
        row.put("version",info?.versionName?:JSONObject.NULL)
        row.put("versionCode",info?.let{version(it)}?:JSONObject.NULL)
        row.put("installedAt",info?.firstInstallTime?.takeIf{it>0}?:JSONObject.NULL)
        row.put("updatedAt",info?.lastUpdateTime?.takeIf{it>0}?:JSONObject.NULL)
        val files=if(a!=null)apkFiles(a)else null
        row.put("apkBytes",files?.sumOf{it.length()}?:JSONObject.NULL)
        row.put("launchable",row.optBoolean("installed")&&try{pm.getLaunchIntentForPackage(pkg)!=null}catch(_:Exception){false})
        if(detail){
            row.put("targetSdk",a?.targetSdkVersion?:JSONObject.NULL).put("minSdk",a?.minSdkVersion?:JSONObject.NULL)
            row.put("installer",try{if(Build.VERSION.SDK_INT>=30)pm.getInstallSourceInfo(pkg).installingPackageName?:JSONObject.NULL else @Suppress("DEPRECATION") (pm.getInstallerPackageName(pkg)?:JSONObject.NULL)}catch(_:Exception){JSONObject.NULL})
            row.put("parts",files?.let{JSONArray(it.map{f->JSONObject().put("name",f.name).put("bytes",f.length())})}?:JSONObject.NULL)
            val arch=linkedSetOf<String>();var readAll=files!=null
            for(file in files?:emptyList())try{ZipFile(file).use{zip->val e=zip.entries();while(e.hasMoreElements()){val name=e.nextElement().name;if(name.startsWith("lib/")&&name.endsWith(".so"))arch.add(name.substringAfter("lib/").substringBefore('/'))}}}catch(_:Exception){readAll=false}
            row.put("architectures",if(readAll)JSONArray(arch.toList().sorted())else JSONObject.NULL)
            val perms=JSONArray()
            info?.requestedPermissions?.forEachIndexed{i,name->perms.put(JSONObject().put("name",name).put("granted",info.requestedPermissionsFlags?.getOrNull(i)?.let{(it and PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0}?:JSONObject.NULL))}
            row.put("permissions",if(info!=null)perms else JSONObject.NULL)
            if(!row.has("storage")&&Build.VERSION.SDK_INT>=26&&a!=null&&row.optBoolean("installed"))try{
                val mgr=context.getSystemService(StorageStatsManager::class.java)
                val stats=mgr?.queryStatsForPackage(a.storageUuid,pkg,Process.myUserHandle())
                if(stats!=null){
                    row.put("storage",JSONObject().put("appBytes",stats.appBytes).put("dataBytes",stats.dataBytes).put("cacheBytes",stats.cacheBytes))
                    row.put("storageSource","Android StorageStats")
                    row.remove("storageError")
                }else row.put("storageError","Android storage service unavailable")
            }catch(e:Exception){
                val prior=row.optString("storageError")
                row.put("storageError",listOf(prior,"Android: "+e.javaClass.simpleName).filter{it.isNotBlank()}.joinToString(" · "))
                row.put("storageAccessRequired",e is SecurityException)
            }
        }
        return row
    }
    @ReactMethod fun inventory(p:Promise)=packageCall(p){s->
        val result=JSONObject(s.inventory(user));val rows=result.getJSONArray("rows")
        for(i in 0 until rows.length())metadata(rows.getJSONObject(i),false)
        result.toString()
    }
    @ReactMethod fun inspectPackage(pkg:String,p:Promise)=packageCall(p){s->metadata(JSONObject(s.inspect(pkg,user)),true).toString()}
    private fun log(pkg:String,action:String,result:JSONObject)=ToolHistory.append(context,pkg,action,user,result)
    @ReactMethod fun packageAction(pkg:String,action:String,risk:String,p:Promise)=packageCall(p){s->
        val result=try{
            if(s is DaemonPackageProxy)check(context.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED&&currentActivity!=null){"Open QTools in the foreground to manage applications"}
            JSONObject(s.change(pkg,user,action,risk))
        }catch(e:Exception){JSONObject().put("ok",false).put("message",e.message?:"Operation failed")}
        log(pkg,action,result);result.toString()
    }
    @ReactMethod fun packageHistory(p:Promise)=submit(packageWorker,p){ToolHistory.read(context)}
    @ReactMethod fun clearPackageHistory(p:Promise)=submit(packageWorker,p){ToolHistory.clear(context);true}
    @ReactMethod fun backupApk(pkg:String,p:Promise)=packageCall(p){s->
        val before=localInfo(pkg)?.let{version(it)}?:error("Package version unavailable; backup cannot be verified")
        try{
            val path=storage.backup(s,pkg,user){localInfo(pkg)?.let{version(it)}==before}
            log(pkg,"backup",JSONObject().put("ok",true).put("message",path));path
        }catch(e:Exception){log(pkg,"backup",JSONObject().put("ok",false).put("message",e.message?:"Backup failed"));throw e}
    }
    @ReactMethod fun databaseUpdate(p:Promise)=submit(packageWorker,p){
        var temp:File?=null
        try{
            val (revision,file)=UadUpdate.fetch(context);temp=file
            // Use the raw binding here so a corrupted previously saved update can be recovered.
            DaemonProvider.beginGame()
            try{
                val daemon=DaemonProvider.selected(context)
                val s:IPackageService=if(daemon)DaemonPackageProxy(DaemonClient(context)) else packages.get()
                val result=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{s.loadDatabase(it,revision)}
                UadUpdate.commit(context,revision,file)
                if(!daemon){configuredBinder=s.asBinder();configuredRevision=revision}
                result
            }finally{DaemonProvider.endGame()}
        }catch(e:Exception){configuredBinder=null;configuredRevision=null;packages.disconnect();throw e}
        finally{temp?.delete();packages.idleAfter()}
    }
    @ReactMethod fun databaseNotice(p:Promise)=submit(storageWorker,p){
        context.assets.open("uad/NOTICE.txt").bufferedReader().use{it.readText()}+"\n"+context.assets.open("uad/LICENSE").bufferedReader().use{it.readText()}
    }
    @ReactMethod fun exportToolText(kind:String,content:String,p:Promise)=submit(storageWorker,p){storage.text(kind,content)}
    @ReactMethod fun copyText(value:String,p:Promise){
        main.post{try{require(value.length<=1_100_000);val mgr=context.getSystemService(ClipboardManager::class.java)?:error("Clipboard unavailable");mgr.setPrimaryClip(ClipData.newPlainText("QTools",value));p.resolve(true)}catch(e:Exception){p.reject("CLIPBOARD",e)}}
    }
    @ReactMethod fun readShellClipboard(p:Promise){
        main.post{try{
            shellForeground()
            val mgr=context.getSystemService(ClipboardManager::class.java)?:error("Clipboard unavailable")
            val clip=mgr.primaryClip
            val value=if(clip!=null&&clip.itemCount>0)clip.getItemAt(0).text?.toString()?:"" else ""
            require(value.length<=16384&&!value.contains('\u0000')){"Clipboard command is too long or invalid"}
            p.resolve(value)
        }catch(e:Exception){p.reject("CLIPBOARD",e)}}
    }
    @ReactMethod fun openAppInfo(pkg:String,p:Promise){
        main.post{try{require(PackagePolicy.validPackage.matches(pkg));(currentActivity?:error("Open QTools first")).startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg)));p.resolve(true)}catch(e:Exception){p.reject("APP_INFO",e)}}
    }
    @ReactMethod fun usageAccessSettings(p:Promise){
        main.post{try{(currentActivity?:error("Open QTools first")).startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));p.resolve(true)}catch(e:Exception){p.reject("USAGE_ACCESS",e)}}
    }
    @ReactMethod fun installerSettings(p:Promise){
        main.post{try{(currentActivity?:error("Open QTools first")).startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+context.packageName)));p.resolve(true)}catch(e:Exception){p.reject("INSTALL",e)}}
    }
    @ReactMethod fun chooseInstall(p:Promise){
        main.post{if(installRequest!=null){p.reject("INSTALL","Picker already open");return@post}
            try{
                require(Build.VERSION.SDK_INT>=28){"APK installation requires Android 9 or newer"}
                check(pm.canRequestPackageInstalls()){"Allow QTools to install unknown apps first"}
                val a=currentActivity?:error("Open QTools first")
                installRequest=p
                a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),installCode)
            }catch(e:Exception){installRequest=null;p.reject("INSTALL",e)}
        }
    }
    @ReactMethod fun installationStatus(p:Promise)=submit(storageWorker,p){ToolInstaller.status(context)}
    @ReactMethod fun continueInstall(p:Promise){
        main.post{try{val intent=ToolInstaller.confirmation(context);(currentActivity?:error("Open QTools first")).startActivity(intent);p.resolve(true)}catch(e:Exception){p.reject("INSTALL",e)}}
    }
    @ReactMethod fun cancelInstall(p:Promise)=submit(storageWorker,p){
        ToolInstaller.cancel(context)
    }
    private fun shellForeground(){check(context.lifecycleState==com.facebook.react.common.LifecycleState.RESUMED&&currentActivity!=null){"Open ADB Shell in the foreground"}}
    private fun domainShell(op:String,args:JSONObject=JSONObject())=DaemonClient(context).call(op,args,timeoutOverrideMs=3500L)
    private fun clearShell(){shellId=null;shellDomain=null;shell.disconnect()}
    private fun cancelOwnedShell(){
        val id=shellId;val domain=shellDomain
        try{if(id!=null&&domain!=null){
            if(domain)domainShell("shell.cancel",JSONObject().put("id",id))else shell.get().cancel(id)
        }}finally{clearShell()}
    }
    private fun resultShell(result:JSONObject,domain:Boolean):String{
        check(result.getString("id")==shellId){"Unexpected shell command"}
        if(result.optString("state")!="running"&&!result.optBoolean("more"))clearShell()
        else if(!domain)shell.idleAfter(40000)
        return result.toString()
    }
    @ReactMethod fun shellIdentity(p:Promise)=submit(shellWorker,p){
        shellForeground()
        val daemon=DaemonProvider.selected(context)
        if(daemon)domainShell("shell.identity")
        else try{JSONObject(shell.get().identity()).put("provider","shizuku").toString()}finally{shell.idleAfter()}
    }
    @ReactMethod fun startShell(command:String,provider:String,p:Promise){
        val generation=shellGeneration.get()
        submit(shellWorker,p){
            shellForeground();check(generation==shellGeneration.get()){"Console closed"}
            check(shellId==null){"A command is already running"}
            var held=false
            try{
                DaemonProvider.beginGame();held=true
                val domain=DaemonProvider.selected(context)
                check(provider==(if(domain)"daemon" else "shizuku")){"Access provider changed"}
                shellForeground();check(generation==shellGeneration.get()){"Console closed"}
                shellDomain=domain
                val result=if(domain){
                    // Record the ID before sending; a lost reply is never replayed.
                    val id=java.util.UUID.randomUUID().toString();shellId=id
                    JSONObject(domainShell("shell.start",JSONObject().put("id",id).put("command",command)))
                }else{
                    val service=shell.get()
                    shellForeground();check(generation==shellGeneration.get()){"Console closed"}
                    JSONObject(service.start(command)).also{shellId=it.getString("id")}
                }
                if(generation!=shellGeneration.get()){cancelOwnedShell();error("Console closed; cancellation requested")}
                resultShell(result,domain)
            }catch(e:Exception){runCatching{cancelOwnedShell()};throw e}
            finally{if(held)DaemonProvider.endGame()}
        }
    }
    @ReactMethod fun readShell(id:String,after:Double,p:Promise)=submit(shellWorker,p){
        require(after.isFinite()&&after>=0&&after==after.toLong().toDouble())
        check(shellId==id){"Command expired"}
        val domain=checkNotNull(shellDomain)
        try{
            shellForeground()
            check(DaemonProvider.selected(context)==domain){"Access provider changed"}
            val result=if(domain)JSONObject(domainShell("shell.read",JSONObject().put("id",id).put("after",after.toLong())))
                else JSONObject(shell.get().read(id,after.toLong()))
            resultShell(result,domain)
        }catch(e:Exception){runCatching{cancelOwnedShell()};throw e}
    }
    @ReactMethod fun cancelShell(id:String,p:Promise)=submit(shellWorker,p){
        check(shellId==id){"Command expired"}
        if(shellDomain==true)domainShell("shell.cancel",JSONObject().put("id",id))else{shell.get().cancel(id);shell.idleAfter(40000)}
        true
    }
    private fun releaseShellInternal(){
        shellGeneration.incrementAndGet()
        try{shellWorker.execute{runCatching{cancelOwnedShell()}}}catch(_:Exception){}
    }
    @ReactMethod fun releaseShell(){releaseShellInternal()}
    @ReactMethod fun loadToolPrefs(p:Promise)=submit(storageWorker,p){prefs.getString("ui","{}")?:"{}"}
    @ReactMethod fun saveToolPrefs(raw:String,p:Promise)=submit(storageWorker,p){
        require(raw.length<=1_000_000){"Tool history too large"};val patch=JSONObject(raw);val data=JSONObject(prefs.getString("ui","{}")?:"{}");for(key in listOf("manager","shell"))if(patch.has(key))data.put(key,patch.getJSONObject(key));check(data.toString().length<=1_000_000);check(prefs.edit().putString("ui",data.toString()).commit());true
    }
    override fun invalidate(){
        closed=true;context.removeActivityEventListener(activityEvents);context.removeLifecycleEventListener(lifecycle)
        watchPackages(false);main.post{installRequest?.reject("CLOSED","QTools closed");installRequest=null}
        releaseShellInternal();packages.close();shell.close();packageWorker.shutdownNow();shellWorker.shutdown();storageWorker.shutdownNow();super.invalidate()
    }
}
