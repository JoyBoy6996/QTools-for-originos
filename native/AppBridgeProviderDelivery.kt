package com.qtools.originos

import android.content.AttributionSource
import android.content.Context
import android.content.pm.ProviderInfo
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.InvocationTargetException

/**
 * External provider acquisition for an app_process shell worker. A normal
 * Context ContentResolver inherits the framework 'android' op package and
 * assumes a registered application thread. Neither is valid for this worker.
 * Use Android's permission-checked external-provider API with the actual
 * shell package. The OS still enforces its normal provider permissions.
 */
internal object AppBridgeProviderDelivery {
    private const val SHELL = "com.android.shell"
    private const val OWNER_USER = 0

    fun send(shell:Context,pkg:String,uid:Int,binder:IBinder):Bundle {
        check(Process.myUid()==2000&&shell.applicationInfo.uid==Process.myUid()){"Bridge requires shell identity"}
        check(shell.packageManager.getPackagesForUid(Process.myUid())?.contains(SHELL)==true){"Shell package identity unavailable"}
        require(pkg.length in 3..255&&uid in 10000..99999)
        val authority=pkg+".shizuku"
        check(HiddenApiBypass.addHiddenApiExemptions(
            "Landroid/app/ActivityManager;","Landroid/app/IActivityManager;",
            "Landroid/app/ContentProviderHolder;","Landroid/content/IContentProvider;"
        )){"External provider API unavailable"}
        val amClass=Class.forName("android.app.ActivityManager")
        val amInterface=Class.forName("android.app.IActivityManager")
        val am=checkNotNull(amClass.getDeclaredMethod("getService").apply{isAccessible=true}.invoke(null)){"Activity manager unavailable"}
        val acquire=amInterface.getMethod("getContentProviderExternal",String::class.java,Int::class.javaPrimitiveType,IBinder::class.java,String::class.java)
        val release=amInterface.getMethod("removeContentProviderExternalAsUser",String::class.java,IBinder::class.java,Int::class.javaPrimitiveType)
        val token=Binder()
        val holder=try{acquire.invoke(am,authority,OWNER_USER,token,"QTools App Bridge")}
        catch(e:InvocationTargetException){throw IllegalStateException("Provider acquisition: "+(e.targetException.message?:"denied"),e.targetException)}
        checkNotNull(holder){"Client provider unavailable"}
        try{
            val holderClass=Class.forName("android.app.ContentProviderHolder")
            val info=holderClass.getField("info").get(holder) as ProviderInfo
            check(info.packageName==pkg&&info.applicationInfo.uid==uid&&info.enabled&&info.exported&&
                AppBridgePolicy.matchesAuthority(info.authority,pkg)&&info.readPermission==AppBridgePolicy.PROVIDER_PERMISSION&&
                info.writePermission==AppBridgePolicy.PROVIDER_PERMISSION){"Acquired provider identity changed"}
            val provider=checkNotNull(holderClass.getField("provider").get(holder)){"Client provider not published; open the client and retry"}
            val type=Class.forName("android.content.IContentProvider")
            val extras=Bundle().apply{putParcelable("moe.shizuku.privileged.api.intent.extra.BINDER",moe.shizuku.api.BinderContainer(binder))}
            val result=try{
                if(Build.VERSION.SDK_INT>=31){
                    val source=AttributionSource.Builder(Process.myUid()).setPackageName(SHELL).build()
                    check(source.uid==Process.myUid()&&source.packageName==SHELL)
                    val call=type.getMethod("call",AttributionSource::class.java,String::class.java,String::class.java,String::class.java,Bundle::class.java)
                    call.invoke(provider,source,authority,"sendBinder",null,extras)
                }else{
                    // Android 11's IContentProvider call uses a package and attribution tag.
                    val call=type.getMethod("call",String::class.java,String::class.java,String::class.java,String::class.java,String::class.java,Bundle::class.java)
                    call.invoke(provider,SHELL,null,authority,"sendBinder",null,extras)
                }
            }catch(e:InvocationTargetException){throw IllegalStateException("Provider delivery: "+(e.targetException.message?:"denied"),e.targetException)}
            return result as? Bundle?:error("Client provider did not respond")
        }finally{
            // Always release our own external reference; binder-token death also
            // releases the reference if the worker is terminated by its deadline.
            try{release.invoke(am,authority,token,OWNER_USER)}
            catch(e:Exception){android.util.Log.w("QToolsAppBridge","Provider reference release failed",e)}
        }
    }
}
