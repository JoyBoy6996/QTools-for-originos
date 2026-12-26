package com.qtools.originos

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

/** Separate in-memory one-use authorization in the UI process. No provider selection. */
internal object SystemShellActivation {
    private var ticket:ManualActivationPolicy.Ticket?=null
    private var receipt:ByteArray?=null
    private var deadline=0L
    private var phase="idle"
    private fun expire(){
        if(deadline>0&&SystemClock.elapsedRealtime()>=deadline)finish("expired")
    }
    private fun finish(next:String){
        ticket?.erase();ticket=null;receipt?.fill(0);receipt=null;deadline=0;phase=next
    }
    @Synchronized fun prepare(c:Context):String{
        expire();check(Process.myUid()/100000==0){"Owner profile required"}
        check(android.os.Build.VERSION.SDK_INT>=26){"Android 8+ required"}
        check(receipt==null){"System activation already in progress"}
        check(runCatching{SystemShellClient(c).identity()}.isFailure){"System Domain already active"}
        finish("idle")
        val token=DaemonWire.random()
        try{
            deadline=SystemClock.elapsedRealtime()+ManualActivationPolicy.TICKET_MS
            phase="waiting";ticket=ManualActivationPolicy.Ticket(token.copyOf(),deadline)
            val entry=QToolsSystemShellLauncher::class.java.name
            val pkg=ManualActivationPolicy.PACKAGE
            return "( [ \"\$(id -u)\" = 1000 ] || { echo 'An authorized UID 1000 shell is required.' >&2; exit 1; }; "+
                "APK=\$(pm path --user 0 $pkg | grep '/base[.]apk$' | cut -c9-); "+
                "[ -n \"\$APK\" ] || { echo 'QTools APK not found.' >&2; exit 1; }; "+
                "printf '%s\\n' '"+DaemonWire.hex(token)+"' | CLASSPATH=\"\$APK\" QTOOLS_DAEMON_APK=\"\$APK\" /system/bin/app_process /system/bin $entry --activate )"
        }finally{token.fill(0)}
    }
    @Synchronized fun status(c:Context):String{
        expire()
        val info=runCatching{SystemShellClient(c).identity()}.getOrNull()
        if(info!=null&&phase!="activating")finish("active")
        else if(info==null&&phase=="active")finish("idle")
        return JSONObject().put("phase",phase).put("connected",info!=null).put("hasKey",SystemShellKey.exists(c)).put("remainingMs",(deadline-SystemClock.elapsedRealtime()).coerceAtLeast(0)).toString()
    }
    @Synchronized fun cancel(){expire();check(receipt==null){"Activation in progress"};finish("idle")}
    @Synchronized fun stop(c:Context){
        expire();check(receipt==null){"Activation in progress"};finish("idle")
        // Only an authenticated instance may be stopped; no process scanning or UID-wide kill.
        SystemShellClient(c).call("stop")
        SystemShellKey.clear(c)
    }
    @Synchronized fun claim(c:Context,arg:String):String{
        expire()
        val parts=arg.split(':');require(parts.size==2)
        val nonce=ManualActivationPolicy.hex(parts[0],32);val proof=ManualActivationPolicy.hex(parts[1],32)
        val token=checkNotNull(ticket).take(SystemClock.elapsedRealtime(),nonce,proof)
        ticket=null
        try{
            receipt=DaemonWire.random();deadline=SystemClock.elapsedRealtime()+ManualActivationPolicy.CLAIM_MS;phase="activating"
            val key=SystemShellKey.getOrCreate(c)
            val payload=key+checkNotNull(receipt)
            try{
                val sn=DaemonWire.random()
                return DaemonWire.hex(sn+DaemonWire.seal(token,"response",sn,nonce,payload))
            }finally{key.fill(0);payload.fill(0)}
        }catch(e:Exception){finish("failed");throw e}
        finally{token.fill(0);nonce.fill(0);proof.fill(0)}
    }
    private fun requireReceipt(arg:String){
        expire()
        val supplied=ManualActivationPolicy.hex(arg,32)
        try{check(receipt?.let{DaemonWire.equal(it,supplied)}==true)}finally{supplied.fill(0)}
    }
    @Synchronized fun complete(c:Context,arg:String):String{
        requireReceipt(arg)
        try{
            val end=minOf(deadline,SystemClock.elapsedRealtime()+18000)
            while(SystemClock.elapsedRealtime()<end){
                val info=runCatching{SystemShellClient(c).identity()}.getOrNull()
                if(info!=null&&SystemClock.elapsedRealtime()<deadline){finish("active");return "active"}
                Thread.sleep(250)
            }
            error("System Domain did not authenticate")
        }catch(e:Exception){finish("failed");throw e}
    }
    @Synchronized fun abort(arg:String):String{requireReceipt(arg);finish("failed");return "aborted"}
    fun installedApk():String{
        check(Process.myUid()==SystemShellPolicy.UID){"System UID required"}
        DumpRunner(5000,65536).use{r->
            check(r.run(listOf("/system/bin/am","get-current-user")).trim()=="0")
            val path=r.run(listOf("/system/bin/pm","path","--user","0",ManualActivationPolicy.PACKAGE)).lineSequence()
                .map{it.trim()}.filter{it.startsWith("package:")&&it.endsWith("/base.apk")}.single().removePrefix("package:")
            val file=File(path)
            check(DaemonContinuityPolicy.validPath(path)&&file.canonicalPath==path&&file.isFile&&file.canRead())
            return path
        }
    }
}

class SystemShellActivationProvider:ContentProvider(){
    override fun onCreate()=true
    override fun call(method:String,arg:String?,extras:Bundle?):Bundle{
        check(Binder.getCallingUid()==SystemShellPolicy.UID){"System UID required"}
        check(method in setOf("claim","complete","abort")&&(extras==null||extras.isEmpty))
        val c=requireNotNull(context).applicationContext;val value=requireNotNull(arg)
        val identity=Binder.clearCallingIdentity()
        return try{
            Bundle().apply{when(method){
                "claim"->putString("payload",SystemShellActivation.claim(c,value))
                "complete"->putString("status",SystemShellActivation.complete(c,value))
                "abort"->putString("status",SystemShellActivation.abort(value))
            }}
        }catch(_:Exception){Bundle().apply{putString("status","internal_error")}}
        finally{Binder.restoreCallingIdentity(identity)}
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=throw UnsupportedOperationException()
    override fun getType(uri:Uri):String?=null
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}

object QToolsSystemShellLauncher {
    private fun call(method:String,arg:String,timeout:Long):String{
        require(method in setOf("claim","complete","abort"))
        return DumpRunner(timeout,4096).use{it.run(listOf("/system/bin/content","call","--user","0","--uri",
            "content://"+SystemShellPolicy.AUTHORITY,"--method",method,"--arg",arg))}
    }
    @JvmStatic fun main(args:Array<String>){
        var receipt:ByteArray?=null
        var committed=false
        try{
            check(Process.myUid()==SystemShellPolicy.UID&&args.contentEquals(arrayOf("--activate")))
            val apk=SystemShellActivation.installedApk()
            check(apk==System.getenv("QTOOLS_DAEMON_APK"))
            val token=FileInputStream(FileDescriptor.`in`).use{ManualActivationPolicy.readToken(it)}
            val nonce=DaemonWire.random()
            try{
                val response=call("claim",DaemonWire.hex(nonce)+":"+DaemonWire.hex(ManualActivationPolicy.proof(token,nonce)),15000)
                val sealed=ManualActivationPolicy.hex(ManualActivationPolicy.response(response,"payload",Regex("[0-9a-f]{224}")),112)
                val payload=DaemonWire.open(token,"response",sealed.copyOfRange(0,32),nonce,sealed.copyOfRange(32,sealed.size))
                try{
                    check(payload.size==64);receipt=payload.copyOfRange(32,64)
                    val builder=ProcessBuilder(DaemonActivationPolicy.launchArgs(QToolsSystemShellMain::class.java.name)
                        .map{if(it=="--nice-name="+DaemonActivationPolicy.PROCESS_NAME)"--nice-name="+SystemShellPolicy.NAME else it})
                        .directory(File("/")).redirectOutput(File("/dev/null")).redirectError(File("/dev/null"))
                    builder.environment().keys.removeAll{it.startsWith("QTOOLS_")||it=="CLASSPATH"}
                    builder.environment()["CLASSPATH"]=apk;builder.environment()["QTOOLS_DAEMON_APK"]=apk
                    val child=builder.start()
                    try{child.outputStream.use{it.write(payload,0,32);it.flush()}}
                    catch(e:Exception){child.destroyForcibly();throw e}
                    // A quick exit may mean an existing listener won the port. Only
                    // authenticated completion determines success, not a process name.
                    child.waitFor(200,TimeUnit.MILLISECONDS)
                }finally{payload.fill(0);sealed.fill(0)}
            }finally{token.fill(0);nonce.fill(0)}
            check(ManualActivationPolicy.response(call("complete",DaemonWire.hex(checkNotNull(receipt)),30000),"status",Regex("active"))=="active")
            committed=true
            try{
                val entry=QToolsSystemShellLauncher::class.java.name.substringBeforeLast('.')+".MainActivity"
                val output=DumpRunner(5000,8192).use{it.run(listOf("/system/bin/am","start","--user","0","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",ManualActivationPolicy.PACKAGE+"/"+entry))}
                check(output.lineSequence().none{it.trim().startsWith("Error")||it.trim().startsWith("Exception")})
                println("UID 1000 Domain active. Opening QTools.")
            }catch(_:Exception){println("UID 1000 Domain active. Open QTools manually.")}
        }catch(_:Exception){
            if(!committed)receipt?.let{runCatching{call("abort",DaemonWire.hex(it),3000)}}
            System.err.println("System Domain activation could not be confirmed. Check Access in QTools.")
            kotlin.system.exitProcess(1)
        }finally{receipt?.fill(0)}
    }
}
