package com.qtools.originos

import android.content.pm.PackageManager
import android.os.Process
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/** Owner UI for local discovery and authenticated diagnostic Bridge control. */
class AppBridgeModule(private val react: ReactApplicationContext) : ReactContextBaseJavaModule(react) {
    private val busy = AtomicBoolean(false)
    override fun getName() = "QToolsAppBridge"

    @ReactMethod fun control(action:String,value:String,promise:Promise) {
        if(action !in setOf("start","stop","status","connect","authorize","allow","deny","clear")||value.length>320){
            promise.reject("BRIDGE_INVALID","Unsupported Bridge request");return
        }
        if(!busy.compareAndSet(false,true)){promise.reject("BRIDGE_BUSY","Bridge operation already in progress");return}
        try{Thread({
            try{
                if(action in setOf("start","connect","authorize","allow"))check(DaemonProvider.selected(react)){"Select QTools Domain first"}
                check(Process.myUid()/100000==0){"Owner profile required"}
                val result=DaemonClient(react).call("bridge."+action,JSONObject().put("value",value),35000L)
                busy.set(false);promise.resolve(result)
            }catch(e:Exception){busy.set(false);promise.reject("BRIDGE_CONTROL",e.message?:"Bridge request failed",e)}
        },"qtools-app-bridge-control").apply{isDaemon=true;start()}}
        catch(e:Exception){busy.set(false);promise.reject("BRIDGE_CONTROL","Could not start Bridge request",e)}
    }

    /** Explicit UI launch only after the verified client has attached. */
    @Suppress("DEPRECATION")
    @ReactMethod fun openClient(pkg:String,confirmed:String,promise:Promise){
        if(pkg.length !in 3..255||confirmed.length!=64||!busy.compareAndSet(false,true)){
            promise.reject("BRIDGE_BUSY","Bridge operation already in progress or invalid client");return
        }
        try{Thread({
            try{
                check(Process.myUid()/100000==0&&DaemonProvider.selected(react)){"Select QTools Domain first"}
                val raw=DaemonClient(react).call("bridge.status",JSONObject().put("value",""),35000L)
                val status=JSONObject(raw)
                val sessions=status.getJSONArray("sessions")
                check(status.optBoolean("active")&&(0 until sessions.length()).any{i->
                    val session=sessions.getJSONObject(i)
                    session.optString("packageName")==pkg&&session.optString("state")=="allowed"&&session.optBoolean("authorized")
                }){"Wait for the client to attach before opening"}
                val info=react.packageManager.getPackageInfo(pkg,PackageManager.GET_SIGNING_CERTIFICATES)
                check(AppBridgeConsentPolicy.matches(AppBridgeConsentIdentity.from(info).token(),confirmed)){"Client changed; approve again"}
                val launch=checkNotNull(react.packageManager.getLaunchIntentForPackage(pkg)){"Client has no launchable activity"}
                check(launch.component?.packageName==pkg){"Client launch target changed"}
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                react.startActivity(launch)
                busy.set(false);promise.resolve("Opened client")
            }catch(e:Exception){busy.set(false);promise.reject("BRIDGE_LAUNCH",e.message?:"Could not open client",e)}
        },"qtools-bridge-launch").apply{isDaemon=true;start()}}
        catch(e:Exception){busy.set(false);promise.reject("BRIDGE_LAUNCH","Could not open client",e)}
    }

    @Suppress("DEPRECATION")
    @ReactMethod fun inspect(promise: Promise) {
        if (!busy.compareAndSet(false, true)) {
            promise.reject("BRIDGE_BUSY", "A compatibility inspection is already running")
            return
        }
        try {
            Thread({
                try {
                    val pm = react.packageManager
                    val owner = Process.myUid() / 100000 == 0
                    val packages = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS)
                    val rows = ArrayList<JSONObject>()
                    var managerInstalled = false
                    for (pkg in packages) {
                        if (pkg.packageName == AppBridgePolicy.MANAGER) managerInstalled = true
                        if (pkg.packageName == react.packageName || pkg.packageName == AppBridgePolicy.MANAGER) continue
                        val declares = pkg.requestedPermissions?.contains(AppBridgePolicy.CLIENT_PERMISSION) == true
                        val providers = pkg.providers.orEmpty().filter {
                            AppBridgePolicy.matchesAuthority(it.authority, pkg.packageName)
                        }
                        if (!declares && providers.isEmpty()) continue
                        val app = pkg.applicationInfo
                        val unique = app != null && pm.getPackagesForUid(app.uid)?.toSet() == setOf(pkg.packageName)
                        val usable = providers.size == 1 && providers.single().let {
                            it.enabled && it.exported && it.readPermission == AppBridgePolicy.PROVIDER_PERMISSION &&
                                it.writePermission == AppBridgePolicy.PROVIDER_PERMISSION
                        }
                        var state = AppBridgePolicy.classify(declares, providers.isNotEmpty(), usable,
                            app?.enabled == true, owner && (app?.uid ?: -1) in 10000..99999, unique)
                        val consent=if(state=="candidate")runCatching{
                            val signed=pm.getPackageInfo(pkg.packageName,PackageManager.GET_SIGNING_CERTIFICATES)
                            check(signed.firstInstallTime==pkg.firstInstallTime&&signed.lastUpdateTime==pkg.lastUpdateTime&&signed.longVersionCode==pkg.longVersionCode&&
                                signed.applicationInfo?.uid==app?.uid&&signed.applicationInfo?.sourceDir==app?.sourceDir){"App changed during scan"}
                            AppBridgeConsentIdentity.from(signed).token()
                        }.getOrNull() else null
                        if(state=="candidate"&&consent==null)state="identity_unavailable"
                        val label = app?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
                        rows.add(JSONObject().put("packageName", pkg.packageName)
                            .put("label", (label ?: pkg.packageName).take(120)).put("state", state)
                            .put("consentToken",consent?:"")
                            .put("canLaunch",state=="candidate"&&runCatching{pm.getLaunchIntentForPackage(pkg.packageName)!=null}.getOrDefault(false)))
                    }
                    val sorted = rows.sortedWith(compareBy<JSONObject> { it.getString("label").lowercase(java.util.Locale.ROOT) }
                        .thenBy { it.getString("packageName") })
                    val result = JSONObject().put("mode", "discovery_only")
                        .put("ownerProfile", owner).put("managerInstalled", managerInstalled)
                        .put("total", sorted.size).put("compatibleTotal",sorted.count{it.optString("state")=="candidate"}).put("truncated", sorted.size > AppBridgePolicy.MAX_ROWS)
                        .put("apps", JSONArray(sorted.take(AppBridgePolicy.MAX_ROWS)))
                    busy.set(false);promise.resolve(result.toString())
                } catch (e: Exception) {
                    busy.set(false);promise.reject("BRIDGE_INSPECTION", "Compatibility inspection unavailable", e)
                }
            }, "qtools-app-bridge-inspect").apply { isDaemon = true; start() }
        } catch (e: Exception) {
            busy.set(false)
            promise.reject("BRIDGE_INSPECTION", "Could not start compatibility inspection", e)
        }
    }
}
