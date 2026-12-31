package com.qtools.originos

import android.os.Process
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileNotFoundException
import org.json.JSONObject

/** Only accessible through the owner-authorized activation UserService. */
internal object DaemonRecovery {
    private fun read(path:String,max:Int):ByteArray=File(path).inputStream().use{src->
        val out=java.io.ByteArrayOutputStream();val buf=ByteArray(1024)
        while(true){val n=src.read(buf);if(n<0)break;check(out.size()+n<=max){"Process metadata exceeds limit"};out.write(buf,0,n)}
        out.toByteArray()
    }
    private fun identity(pid:Int):DaemonRecoveryPolicy.Identity?{
        require(pid>1&&pid!=Process.myPid())
        val root="/proc/"+pid
        try{
            val first=DaemonRecoveryPolicy.parseStat(String(read(root+"/stat",8192),Charsets.UTF_8))
            if(first.state=='Z'||first.state=='X')return null
            check(DaemonRecoveryPolicy.parseUid(String(read(root+"/status",32768),Charsets.UTF_8))){"Process UID changed"}
            val args=String(read(root+"/cmdline",16384),Charsets.UTF_8).split('\u0000').filter{it.isNotEmpty()}
            check(DaemonRecoveryPolicy.commandMatches(args)){"Process command line is not a QTools daemon"}
            val exe=Os.readlink(root+"/exe")
            check(DaemonRecoveryPolicy.executableMatches(exe)){"Process executable is not app_process"}
            val last=DaemonRecoveryPolicy.parseStat(String(read(root+"/stat",8192),Charsets.UTF_8))
            check(first.started==last.started){"Process identity changed"}
            if(last.state=='Z'||last.state=='X')return null
            return DaemonRecoveryPolicy.Identity(pid,last.started)
        }catch(e:Exception){
            // A genuinely exited process is harmless. An inaccessible live process
            // is not treated as absent or killed without verification.
            if(e is FileNotFoundException||e is ErrnoException){
                try{Os.stat(root)}
                catch(missing:ErrnoException){if(missing.errno==OsConstants.ENOENT||missing.errno==OsConstants.ESRCH)return null}
            }
            throw IllegalStateException("Cannot verify QTools daemon PID "+pid+"; no signal sent to that PID",e)
        }
    }
    private fun scan(runner:DumpRunner):List<DaemonRecoveryPolicy.Identity>{
        val rows=runner.run(listOf("/system/bin/ps","-A","-o","PID,UID,NAME,ARGS"))
        return DaemonRecoveryPolicy.candidates(rows,Process.myPid()).mapNotNull{identity(it)}
    }
    private fun signal(expected:DaemonRecoveryPolicy.Identity,signal:Int){
        val actual=identity(expected.pid)?:return
        check(actual==expected){"Process identity changed; refusing to signal recycled PID"}
        try{Os.kill(expected.pid,signal)}
        catch(e:ErrnoException){if(e.errno!=OsConstants.ESRCH)throw e}
    }
    fun requireAbsent(){
        check(Process.myUid()==2000){"ADB shell UID required"}
        DumpRunner(3000,2_000_000).use{runner->
            check(scan(runner).isEmpty()){"Existing Domain process detected. Use Recover Domain."}
        }
    }
    fun stopAll():String{
        check(Process.myUid()==2000){"ADB shell UID required"}
        val runner=DumpRunner(3000,2_000_000)
        try{
            check(runner.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Android owner profile must be active"}
            val initial=scan(runner)
            val seen=linkedSetOf<DaemonRecoveryPolicy.Identity>()
            seen.addAll(initial)
            for(p in initial)signal(p,OsConstants.SIGTERM)
            if(initial.isNotEmpty())SystemClock.sleep(400)
            // A second verified scan covers older processes and slow shutdown.
            // Never signal an arbitrary port owner or unrelated shell process.
            val remaining=scan(runner)
            seen.addAll(remaining)
            for(p in remaining)signal(p,OsConstants.SIGKILL)
            if(remaining.isNotEmpty())SystemClock.sleep(300)
            var survivors=scan(runner)
            val until=SystemClock.elapsedRealtime()+1500L
            while(survivors.isNotEmpty()&&SystemClock.elapsedRealtime()<until){
                SystemClock.sleep(150)
                survivors=scan(runner)
            }
            check(survivors.isEmpty()){"QTools daemon processes still present; retry recovery. No unrelated process was stopped."}
            return JSONObject().put("stopped",seen.size).put("remaining",0).toString()
        }finally{runner.close()}
    }
}
