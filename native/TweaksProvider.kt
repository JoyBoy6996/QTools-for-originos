package com.qtools.originos

import android.content.AttributionSource
import android.content.ContentValues
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Process
import java.lang.reflect.Method

/** Same owner-shell SettingsProvider INSERT approach as FrameEngineSettings.
 * Only typed tweak keys reach this adapter. No general URI or command input.
 */
internal class TweaksProvider:AutoCloseable {
    private val token=Binder()
    private var manager:Any?=null
    private var provider:Any?=null
    private var attribution:AttributionSource?=null
    private var insert:Method?=null
    private fun connect(){
        check(Build.VERSION.SDK_INT>=31&&Process.myUid()==2000){"Provider Binder unavailable"}
        if(provider!=null)return
        try{
            val am=Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
                ?:error("ActivityManager unavailable")
            val get=am.javaClass.methods.single{it.name=="getContentProviderExternal"&&it.parameterCount==4}
            val holder=get.invoke(am,"settings",0,token,"*cmd*")?:error("Settings provider unavailable")
            manager=am
            val remote=holder.javaClass.getField("provider").get(holder)?:error("Provider missing")
            insert=remote.javaClass.methods.single{it.name=="insert"&&it.parameterCount==4&&it.parameterTypes[0]==AttributionSource::class.java}
            attribution=AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build()
            provider=remote
        }catch(e:Exception){close();throw e}
        catch(e:LinkageError){close();throw e}
    }
    fun write(key:TweaksPolicy.Key,value:String){
        connect()
        val values=ContentValues().apply{put("name",key.row);put("value",value)}
        try{insert!!.invoke(provider,attribution,Uri.parse("content://settings/"+key.table),values,null)}
        catch(e:java.lang.reflect.InvocationTargetException){throw IllegalStateException(e.targetException.message?:"Provider INSERT rejected",e)}
    }
    override fun close(){
        manager?.let{am->
            try{am.javaClass.methods.firstOrNull{it.name=="removeContentProviderExternalAsUser"&&it.parameterCount==3}?.invoke(am,"settings",token,0)}
            catch(_:Exception){}
            catch(_:LinkageError){}
        }
        manager=null;provider=null;attribution=null;insert=null
    }
}
