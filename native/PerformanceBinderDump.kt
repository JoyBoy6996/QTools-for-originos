package com.qtools.originos

import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean

/** Bounded, fixed-scope read-only Binder dumps. A wedged or incompatible route
 * is retired for the service lifetime; the caller retains the existing CLI.
 */
internal class PerformanceBinderDump(private val service:String):AutoCloseable {
    init{require(service in setOf("SurfaceFlinger","activity"))}
    private val writer=Executors.newSingleThreadExecutor{r->Thread(r,"qtools-binder-dump").apply{isDaemon=true}}
    private val reader=Executors.newSingleThreadExecutor{r->Thread(r,"qtools-binder-read").apply{isDaemon=true}}
    private var cached:IBinder?=null
    @Volatile private var retired=false
    val successes=AtomicLong()
    val failures=AtomicLong()
    private fun binder():IBinder {
        check(Process.myUid()==2000){"Shell UID required"}
        cached?.takeIf{it.isBinderAlive}?.let{return it}
        val manager=Class.forName("android.os.ServiceManager")
        val found=manager.getMethod("getService",String::class.java).invoke(null,service) as? IBinder
            ?:error("Service unavailable")
        cached=found
        return found
    }
    @Synchronized fun read(args:Array<out String>,valid:(String)->Boolean):String? {
        if(retired||Thread.currentThread().isInterrupted)return null
        require(if(service=="activity")args.contentEquals(arrayOf("activities")) else
            args.contentEquals(arrayOf("--list"))||(args.size==2&&args[0]=="--latency"))
        try{
            val pipe=ParcelFileDescriptor.createPipe()
            val input=pipe[0];val output=pipe[1]
            // Once the writer starts, only it may close its FD. Closing it from
            // the caller during a timed-out Binder transaction risks FD reuse.
            val writerClaim=AtomicBoolean(false)
            try{
                val deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(1200)
                val reading=reader.submit<String>{
                    ParcelFileDescriptor.AutoCloseInputStream(input).use{stream->
                        val bytes=java.io.ByteArrayOutputStream()
                        val chunk=ByteArray(8192)
                        while(true){
                            val n=stream.read(chunk)
                            if(n<0)break
                            check(bytes.size()+n<=2_000_000){"Binder dump exceeded limit"}
                            bytes.write(chunk,0,n)
                        }
                        bytes.toString("UTF-8")
                    }
                }
                val writing=writer.submit {
                    if(writerClaim.compareAndSet(false,true)){
                        try{binder().dump(output.fileDescriptor,Array(args.size){args[it]})}
                        finally{runCatching{output.close()}}
                    }
                }
                val wait=PerformanceDeadlineWait(deadline)
                try{
                    val raw=wait.await(reading)
                    wait.await(writing)
                    // A normal stop drains the in-flight operation before reuse.
                    // Cancellation is not evidence of an incompatible Binder.
                    if(wait.interrupted||Thread.currentThread().isInterrupted)return null
                    check(valid(raw)){"Unexpected Binder dump format"}
                    successes.incrementAndGet()
                    return raw
                }finally{
                    reading.cancel(true);writing.cancel(true)
                    wait.restoreInterrupt()
                }
            }finally{
                runCatching{input.close()}
                // If the writer was rejected or cancelled before starting, reclaim it.
                if(writerClaim.compareAndSet(false,true))runCatching{output.close()}
            }
        }catch(e:InterruptedException){Thread.currentThread().interrupt();return null}
        catch(_:Exception){}
        catch(_:LinkageError){}
        failures.incrementAndGet()
        close()
        return null
    }
    override fun close(){retired=true;writer.shutdownNow();reader.shutdownNow()}
}
