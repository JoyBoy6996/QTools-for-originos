package com.qtools.originos

import android.os.Binder
import android.os.ParcelFileDescriptor
import moe.shizuku.server.IRemoteProcess
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A tracked child process belonging to one authorized client process.
 * Streams are direct bounded pipes, not accumulated in the Bridge heap.
 * Revocation destroys the tracked child and closes all server-owned pipe ends.
 * Commands are shell-level capabilities; detached descendants or completed side
 * effects are not guaranteed to be reversible.
 */
internal class AppBridgeRemoteProcess(
    private val child:java.lang.Process,
    private val uid:Int, private val pid:Int,
    private val authorize:()->Unit,
    private val onClosed:(AppBridgeRemoteProcess)->Unit
):IRemoteProcess.Stub(){
    private val stopped=AtomicBoolean(false)
    private val lock=Any()
    private val stdin=ParcelFileDescriptor.createPipe()
    private val stdout=try{ParcelFileDescriptor.createPipe()}catch(e:Exception){stdin.forEach{runCatching{it.close()}};throw e}
    private val stderr=try{ParcelFileDescriptor.createPipe()}catch(e:Exception){(stdin+stdout).forEach{runCatching{it.close()}};throw e}
    private val offered=arrayOf<ParcelFileDescriptor?>(stdin[1],stdout[0],stderr[0])
    private val serverEnds=arrayOf(stdin[0],stdout[1],stderr[1])
    private var deadline:ScheduledFuture<*>?=null
    private var reaper:ScheduledFuture<*>?=null
    private var exitedAt=0L
    private fun caller(){check(Binder.getCallingUid()==uid&&Binder.getCallingPid()==pid){"Unexpected remote process caller"}}
    private fun verify(){caller();authorize()}
    fun startPumps(){
        check(!stopped.get())
        deadline=timers.schedule({stop()},10,TimeUnit.MINUTES)
        reaper=timers.scheduleWithFixedDelay({
            if(!child.isAlive){val now=android.os.SystemClock.elapsedRealtime();if(exitedAt==0L)exitedAt=now else if(now-exitedAt>=60_000)stop()}
        },5,5,TimeUnit.SECONDS)
        pump("stdin",ParcelFileDescriptor.AutoCloseInputStream(serverEnds[0]),child.outputStream)
        pump("stdout",child.inputStream,ParcelFileDescriptor.AutoCloseOutputStream(serverEnds[1]))
        pump("stderr",child.errorStream,ParcelFileDescriptor.AutoCloseOutputStream(serverEnds[2]))
    }
    private fun pump(name:String,source:InputStream,target:OutputStream){
        Thread({
            try{source.use{input->target.use{output->
                val buffer=ByteArray(8192);var total=0L
                while(!stopped.get()){
                    val n=input.read(buffer);if(n<0)break
                    total+=n;if(total>MAX_STREAM_BYTES){stop();break}
                    output.write(buffer,0,n);output.flush()
                }
            }}}catch(_:Exception){
                // A closed client pipe or exited process is normal. If the
                // stream limit is exceeded, the corresponding child is stopped.
                if(child.isAlive&&!stopped.get()&&name!="stdin")stop()
            }
        },"qtools-bridge-"+name).apply{isDaemon=true;start()}
    }
    private fun take(index:Int):ParcelFileDescriptor{
        verify()
        return synchronized(lock){
            check(!stopped.get()){"Remote process closed"}
            val fd=checkNotNull(offered[index]){"Stream already opened"}
            offered[index]=null
            fd
        }
    }
    override fun getOutputStream()=take(0)
    override fun getInputStream()=take(1)
    override fun getErrorStream()=take(2)
    override fun waitFor():Int{verify();return child.waitFor()}
    override fun exitValue():Int{verify();return child.exitValue()}
    override fun alive():Boolean{caller();return !stopped.get()&&child.isAlive}
    override fun waitForTimeout(timeout:Long,unit:String?):Boolean{
        verify();require(timeout>=0)
        val seconds=TimeUnit.valueOf(checkNotNull(unit)).toMillis(timeout).coerceIn(0L,600_000L)
        return child.waitFor(seconds,TimeUnit.MILLISECONDS)
    }
    override fun destroy(){caller();stop()}
    fun stop(){
        if(!stopped.compareAndSet(false,true))return
        deadline?.cancel(false);reaper?.cancel(false)
        // Do not signal a numeric PID: only destroy the Process object that we created.
        runCatching{child.destroyForcibly()}
        synchronized(lock){offered.forEachIndexed{i,fd->runCatching{fd?.close()};offered[i]=null}}
        serverEnds.forEach{runCatching{it.close()}}
        onClosed(this)
    }
    companion object {
        private const val MAX_STREAM_BYTES=32L*1024L*1024L
        private val timers=ScheduledThreadPoolExecutor(1){r->Thread(r,"qtools-bridge-deadline").apply{isDaemon=true}}.apply{removeOnCancelPolicy=true}
        fun launch(request:AppBridgeExecutionPolicy.Request,uid:Int,pid:Int,authorize:()->Unit,onClosed:(AppBridgeRemoteProcess)->Unit):AppBridgeRemoteProcess{
            val dir=File(request.directory)
            check(dir.isDirectory){"Process directory unavailable"}
            val builder=ProcessBuilder(request.argv).directory(dir)
            builder.environment().apply{clear();putAll(request.environment)}
            val child=builder.start()
            try{return AppBridgeRemoteProcess(child,uid,pid,authorize,onClosed)}
            catch(e:Exception){runCatching{child.destroyForcibly()};throw e}
        }
    }
}
