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

/** Local, explicitly requested discovery only. No Binder delivery or permission grants. */
class AppBridgeModule(private val react: ReactApplicationContext) : ReactContextBaseJavaModule(react) {
    private val busy = AtomicBoolean(false)
    override fun getName() = "QToolsAppBridge"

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
                        val state = AppBridgePolicy.classify(declares, providers.isNotEmpty(), usable,
                            app?.enabled == true, owner && (app?.uid ?: -1) in 10000..99999, unique)
                        val label = app?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
                        rows.add(JSONObject().put("packageName", pkg.packageName)
                            .put("label", (label ?: pkg.packageName).take(120)).put("state", state))
                    }
                    val sorted = rows.sortedWith(compareBy<JSONObject> { it.getString("label").lowercase(java.util.Locale.ROOT) }
                        .thenBy { it.getString("packageName") })
                    val result = JSONObject().put("mode", "discovery_only")
                        .put("ownerProfile", owner).put("managerInstalled", managerInstalled)
                        .put("total", sorted.size).put("truncated", sorted.size > AppBridgePolicy.MAX_ROWS)
                        .put("apps", JSONArray(sorted.take(AppBridgePolicy.MAX_ROWS)))
                    promise.resolve(result.toString())
                } catch (e: Exception) {
                    promise.reject("BRIDGE_INSPECTION", "Compatibility inspection unavailable", e)
                } finally { busy.set(false) }
            }, "qtools-app-bridge-inspect").apply { isDaemon = true; start() }
        } catch (e: Exception) {
            busy.set(false)
            promise.reject("BRIDGE_INSPECTION", "Could not start compatibility inspection", e)
        }
    }
}
