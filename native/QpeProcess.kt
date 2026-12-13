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
import android.os.ParcelFileDescriptor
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
    // Keep large histories off the Binder transaction buffer. The anonymous
    // unlinked file is app-private; the receiving descriptor owns its lifetime.
    fun value(c:Context,method:String,args:Bundle?=null):String=readValue(call(c,method,args))
    fun readValue(reply:Bundle):String{
        reply.getString("value")?.let{return it}
        @Suppress("DEPRECATION") val fd=reply.getParcelable<ParcelFileDescriptor>("file")?:error("Engine response missing")
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use{input->
            val output=java.io.ByteArrayOutputStream()
            val buf=ByteArray(8192)
            while(true){val n=input.read(buf);if(n<0)break;require(output.size()+n<=MAX_RESPONSE);output.write(buf,0,n)}
            output.toString("UTF-8")
        }
    }
    private const val MAX_RESPONSE=32*1024*1024
    fun reply(c:Context,value:String):Bundle{
        if(value.length<=32768)return Bundle().apply{putString("value",value)}
        val bytes=value.toByteArray(Charsets.UTF_8);require(bytes.size<=MAX_RESPONSE){"Engine response too large"}
        val file=File.createTempFile("qpe-response-",".tmp",c.cacheDir)
        var fd:ParcelFileDescriptor?=null
        try{
            file.writeBytes(bytes)
            val opened=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
            fd=opened
            check(file.delete()){"Unable to unlink private response"}
            return Bundle().apply{putParcelable("file",opened)}.also{fd=null}
        }finally{fd?.close();file.delete()}
    }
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
            "engine.resource"->Bundle().apply{
                putDouble("pss",android.os.Debug.getPss()/1024.0)
                putDouble("cpu",Process.getElapsedCpuTime()/1000.0)
            }
            "monitor.active"->Bundle().apply{putBoolean("active",OverlayRuntime.reading?.active==true)}
            "games.contains"->Bundle().apply{
                putBoolean("included",c.getSharedPreferences("qtools_games",Context.MODE_PRIVATE)
                    .getStringSet("extra_games",emptySet()).orEmpty().contains(requireNotNull(a.getString("pkg"))))
            }
            else->when{
                method.startsWith("battery.")->QpeProcess.reply(c,QpeBatteryRpc.execute(c,method,a))
                method.startsWith("monitor.")->QpeMonitorRpc.execute(c,method.removePrefix("monitor."),a)
                else->throw IllegalArgumentException("Unsupported QTools state operation")
            }
        }
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=null
    override fun getType(uri:Uri):String?=null
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
