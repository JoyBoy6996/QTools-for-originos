package com.qtools.originos

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import java.io.FileInputStream
import java.io.FileDescriptor
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import org.json.JSONObject

/** No shared port, credential, provider selection, monitoring engine or general shell. */
internal object SystemShellKey {
    private fun file(c:Context)=AtomicFile(File(c.noBackupFilesDir,"qtools-system-shell-key-v1"))
    @Synchronized fun exists(c:Context)=file(c).baseFile.exists()
    @Synchronized fun read(c:Context)=DaemonWire.key(String(file(c).readFully(),Charsets.US_ASCII))
    @Synchronized fun getOrCreate(c:Context):ByteArray{
        try{return read(c)}catch(_:java.io.FileNotFoundException){}
        val key=DaemonWire.random();val storage=file(c);val out=storage.startWrite()
        try{out.write(DaemonWire.hex(key).toByteArray(Charsets.US_ASCII));storage.finishWrite(out)}
        catch(e:Exception){storage.failWrite(out);key.fill(0);throw e}
        return key
    }
    @Synchronized fun clear(c:Context){file(c).delete();check(!file(c).baseFile.exists())}
}

internal class SystemShellClient(private val c:Context){
    fun call(op:String,args:JSONObject=JSONObject()):String{
        require(op in SystemShellPolicy.operations)
        check(Process.myUid()/100000==0){"Owner profile required"}
        val key=SystemShellKey.read(c)
        try{Socket(Proxy.NO_PROXY).use{s->
            val end=DaemonSocketIO.deadline(3500)
            s.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127,0,0,1)),SystemShellPolicy.PORT),1500)
            s.tcpNoDelay=true
            val cn=DaemonWire.random()
            DaemonSocketIO.write(s,cn)
            val sn=DaemonSocketIO.read(s,32,end)
            val proof=DaemonSocketIO.read(s,32,end)
            check(DaemonWire.equal(proof,DaemonWire.tag(key,"server-proof",sn,cn))){"System Domain authentication failed"}
            val request=JSONObject().put("version",DaemonWire.VERSION).put("op",op).put("apk",c.applicationInfo.sourceDir).put("args",args)
            val sealed=DaemonWire.seal(key,"request",sn,cn,request.toString().toByteArray(Charsets.UTF_8))
            DaemonSocketIO.write(s,DaemonWire.header(sealed.size,DaemonWire.MAX_REQUEST+16),sealed)
            val reply=DaemonWire.open(key,"response",sn,cn,DaemonSocketIO.frame(s,DaemonWire.MAX_REPLY+16,end))
            val json=JSONObject(String(reply,Charsets.UTF_8))
            check(json.getInt("version")==DaemonWire.VERSION&&json.getInt("uid")==SystemShellPolicy.UID){"System Domain identity mismatch"}
            check(json.getBoolean("ok")){json.optString("error","System Domain request rejected")}
            return json.getString("value")
        }}finally{key.fill(0)}
    }
    fun identity()=JSONObject(call("identity")).also{
        check(it.getInt("uid")==SystemShellPolicy.UID&&it.getString("provider")=="system"){"System Domain identity mismatch"}
    }
}

object QToolsSystemShellMain {
    @JvmStatic fun main(args:Array<String>){
        if(Process.myUid()!=SystemShellPolicy.UID||!args.contentEquals(arrayOf("--key-stdin")))kotlin.system.exitProcess(1)
        try{
            val apk=SystemShellActivation.installedApk()
            check(apk==System.getenv("QTOOLS_DAEMON_APK"))
            val key=FileInputStream(FileDescriptor.`in`).use{DaemonActivationPolicy.readKey(it)}
            try{serve(key,apk)}finally{key.fill(0)}
        }catch(_:Exception){kotlin.system.exitProcess(1)}
    }
    private fun serve(key:ByteArray,apk:String){
        val context=File("/proc/self/attr/current").readText().trim().trimEnd('\u0000')
        check(context.isNotBlank()&&!context.contains("untrusted_app")){"Unsupported SELinux context"}
        var stopped=false
        var last=SystemClock.elapsedRealtime()
        val timer=java.util.concurrent.ScheduledThreadPoolExecutor(1).apply{removeOnCancelPolicy=true}
        try{ShellEngine(launch={command->
            check(Process.myUid()==SystemShellPolicy.UID)
            val builder=ProcessBuilder(SystemShellPolicy.argv(command)).directory(File("/"))
            builder.environment().keys.removeAll{it=="CLASSPATH"||it.startsWith("QTOOLS_")}
            builder.start()
        }).use{engine->
            ServerSocket().use{listener->
                listener.reuseAddress=true
                listener.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127,0,0,1)),SystemShellPolicy.PORT),4)
                listener.soTimeout=1000
                while(!stopped&&SystemClock.elapsedRealtime()-last<24L*60*60*1000){
                    val socket=try{listener.accept()}catch(_:SocketTimeoutException){continue}
                    socket.use connection@{s->
                        if(!s.inetAddress.isLoopbackAddress)return@connection
                        val deadline=timer.schedule({runCatching{s.close()}},3,java.util.concurrent.TimeUnit.SECONDS)
                        try{
                            val end=DaemonSocketIO.deadline(3000)
                            val cn=DaemonSocketIO.read(s,32,end)
                            val sn=DaemonWire.random()
                            DaemonSocketIO.write(s,sn,DaemonWire.tag(key,"server-proof",sn,cn))
                            val request=JSONObject(String(DaemonWire.open(key,"request",sn,cn,
                                DaemonSocketIO.frame(s,DaemonWire.MAX_REQUEST+16,end)),Charsets.UTF_8))
                            val reply=JSONObject().put("version",DaemonWire.VERSION).put("uid",Process.myUid())
                            try{
                                check(request.getInt("version")==DaemonWire.VERSION)
                                val op=request.getString("op");val a=request.getJSONObject("args")
                                check(op in SystemShellPolicy.operations)
                                check(op=="stop"||request.getString("apk")==apk){"QTools updated. Stop and reactivate System Domain."}
                                val value=when(op){
                                    "identity"->{check(a.length()==0);JSONObject().put("uid",Process.myUid()).put("provider","system").put("selinux",context).put("recoverable",true).put("jobId",engine.currentId()?:JSONObject.NULL).toString()}
                                    "start"->{check(a.length()==2);val cmd=a.getString("command");SystemShellPolicy.argv(cmd);engine.start(cmd,a.getString("id"))}
                                    "read"->{check(a.length()==2);engine.read(a.getString("id"),a.getLong("after"))}
                                    "cancel"->{check(a.length()==1);engine.cancel(a.getString("id"));"true"}
                                    "ack"->{check(a.length()==2);engine.acknowledge(a.getString("id"),a.getLong("cursor"));"true"}
                                    "stop"->{check(a.length()==0);stopped=true;"true"}
                                    else->error("Unsupported operation")
                                }
                                last=SystemClock.elapsedRealtime();reply.put("ok",true).put("value",value)
                            }catch(e:Exception){reply.put("ok",false).put("error",e.message?.take(200)?:"System Domain request rejected")}
                            val encrypted=DaemonWire.seal(key,"response",sn,cn,reply.toString().toByteArray(Charsets.UTF_8))
                            DaemonSocketIO.write(s,DaemonWire.header(encrypted.size,DaemonWire.MAX_REPLY+16),encrypted)
                        }catch(_:Exception){}finally{deadline.cancel(false)}
                    }
                }
            }
        }}finally{timer.shutdownNow()}
    }
}
