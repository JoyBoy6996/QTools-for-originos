package com.qtools.originos

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Process
import java.io.File

/** One app-UID native engine process; no privileged daemon or exported control API. */
internal object QpeProcess {
    fun isEngine(c:Context):Boolean {
        val name=if(Build.VERSION.SDK_INT>=28)Application.getProcessName()
            else File("/proc/self/cmdline").readText().substringBefore('\u0000')
        return name==c.packageName+":engine"
    }
    fun call(c:Context,method:String,args:Bundle?=null):Bundle =
        c.contentResolver.call(Uri.parse("content://"+c.packageName+".qpe"),method,null,args)
            ?:error("QTools engine unavailable")
}

/** Private same-UID state endpoint. Its process owns the preference writers. */
class QpeStateProvider:ContentProvider(){
    override fun onCreate()=true
    override fun call(method:String,arg:String?,extras:Bundle?):Bundle{
        check(Binder.getCallingUid()==Process.myUid()){"QTools owner required"}
        val c=requireNotNull(context).applicationContext
        check(QpeProcess.isEngine(c))
        val a=extras?:Bundle()
        return when(method){
            "provider.get"->Bundle().apply{
                putBoolean("daemon",DaemonProvider.selected(c));putLong("notBefore",DaemonProvider.notBefore(c))
            }
            "provider.set"->{
                DaemonProvider.persistSelection(c,a.getBoolean("daemon"),a.getLong("notBefore"));Bundle()
            }
            "frame.config"->Bundle().apply{
                putString("value",FrameEngineRuntime.config(c).json().toString());putBoolean("pending",FrameEngineRuntime.pending(c))
            }
            "frame.state"->Bundle().apply{putString("value",FrameEngineRuntime.state(c))}
            "frame.save"->{FrameEngineRuntime.save(c,FrameEngineConfig.parse(requireNotNull(a.getString("config"))));Bundle()}
            "frame.edit"->{
                FrameEngineRuntime.compareAndSave(c,FrameEngineConfig.parse(requireNotNull(a.getString("expected"))),
                    FrameEngineConfig.parse(requireNotNull(a.getString("config"))));Bundle()
            }
            "frame.stop"->{FrameEngineRuntime.stop(c);Bundle()}
            "frame.ensure"->{FrameEngineRuntime.ensure(c);Bundle()}
            else->throw IllegalArgumentException("Unsupported QTools state operation")
        }
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=null
    override fun getType(uri:Uri):String?=null
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
