package com.qtools.originos

import android.content.AttributionSource
import android.content.ContentValues
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import java.lang.reflect.Method

/**
 * OriginOS settings client, modeled on SolCube's provider GET/INSERT mechanism.
 * Only the four typed Frame Engine keys are accepted. No settings put/update.
 * Owner/caller authorization and active user checks must also be enforced by
 * the enclosing provider service before this adapter is made reachable.
 */
internal class FrameEngineSettings : FrameEngineTransaction.Settings, AutoCloseable {
    private val runner=DumpRunner(2500,8192)
    private val token=Binder()
    private var manager:Any?=null
    private var provider:Any?=null
    private var attribution:AttributionSource?=null
    private var call:Method?=null
    private var insert:Method?=null
    private val retry=FrameEngineRetry(SystemClock::elapsedRealtime)
    var lastTransport="uninitialized"
        private set
    var lastWriteTransport="uninitialized"
        private set

    private fun guard(){
        check(Process.myUid()==2000){"Authorized shell UID required"}
    }
    private fun connect():Boolean{
        if(provider!=null)return true
        if(!retry.ready())return false
        return try{
            guard()
            val am=Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
                ?:error("ActivityManager unavailable")
            val get=am.javaClass.methods.single{it.name=="getContentProviderExternal"&&it.parameterCount==4}
            val holder=get.invoke(am,"settings",0,token,"*cmd*")?:error("Settings provider unavailable")
            manager=am
            val remote=holder.javaClass.getField("provider").get(holder)?:error("Provider missing")
            val c=remote.javaClass.methods.single{it.name=="call"&&it.parameterCount==5&&it.parameterTypes[0]==AttributionSource::class.java}
            val i=remote.javaClass.methods.single{it.name=="insert"&&it.parameterCount==4&&it.parameterTypes[0]==AttributionSource::class.java}
            attribution=AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build()
            call=c;insert=i;provider=remote
            retry.connected()
            true
        }catch(_:Exception){release();false}
        catch(_:LinkageError){release();false}
    }
    private fun release(){
        manager?.let{am->
            try{
                am.javaClass.methods.firstOrNull{it.name=="removeContentProviderExternalAsUser"&&it.parameterCount==3}
                    ?.invoke(am,"settings",token,0)
            }catch(_:Exception){}
            catch(_:LinkageError){}
        }
        manager=null;provider=null;attribution=null;call=null;insert=null
        retry.failed()
    }
    private fun command(vararg args:String):String{
        val out=runner.run(args.toList()).trim()
        check(!Regex("(?im)^\\s*(Error|Exception|SecurityException|Permission denial|Permission denied|Failed to)\\b").containsMatchIn(out)){
            out.take(300)
        }
        return out
    }
    @Synchronized override fun read(key:FrameEnginePolicy.Key):String?{
        guard()
        if(connect()){
            try{
                val args=Bundle().apply{putInt("_user",0)}
                val b=call!!.invoke(provider,attribution,"settings","GET_"+key.table,key.setting,args) as? Bundle
                    ?:error("Missing provider reply")
                check(b.containsKey("value")){"Unexpected Settings Provider response"}
                lastTransport="binder"
                return b.getString("value")
            }catch(_:Exception){release()}
            catch(_:LinkageError){release()}
        }
        val raw=command("/system/bin/settings","--user","0","get",key.table,key.setting)
        lastTransport="cli"
        // The four vendor keys have structured values; literal "null" is
        // not a valid request or baseline. The CLI uses it for absence.
        check(raw.isNotBlank()){"Empty settings readback"}
        return if(raw=="null")null else raw
    }
    @Synchronized override fun write(key:FrameEnginePolicy.Key,value:String?){
        guard()
        if(value==null){
            // Restore an absent row using the provider CLI; transaction checks readback.
            command("/system/bin/content","delete","--user","0","--uri","content://settings/"+key.table,
                "--where","name='"+key.setting+"'")
            lastWriteTransport="cli"
            return
        }
        val before=read(key)
        if(before==value)return
        if(connect()){
            try{
                val cv=ContentValues().apply{put("name",key.setting);put("value",value)}
                insert!!.invoke(provider,attribution,Uri.parse("content://settings/"+key.table),cv,null)
                lastWriteTransport="binder"
                if(read(key)==value)return
                // Binder can silently reject a write. Only try CLI if the
                // original value is still present; never fight an external edit.
            }catch(_:Exception){release()}
            catch(_:LinkageError){release()}
            val actual=read(key)
            if(actual==value)return
            check(actual==before){"Vendor changed value during Binder write"}
        }
        check(read(key)==before){"Vendor setting changed before fallback"}
        command("/system/bin/content","insert","--user","0","--uri","content://settings/"+key.table,
            "--bind","name:s:"+key.setting,"--bind","value:s:"+value.replace(":","\\:"))
        lastWriteTransport="cli"
    }
    @Synchronized override fun close(){release();runner.close()}
}
