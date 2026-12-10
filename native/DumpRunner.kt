package com.qtools.originos

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.ExecutionException

/** A hard client-side deadline in addition to dumpsys's own service timeout. */
internal class DumpRunner(private val deadlineMs: Long = 4500L, private val maxChars: Int = 2_000_000) : AutoCloseable {
    private val readers = Executors.newFixedThreadPool(3) { runnable ->
        Thread(runnable, "qtools-dump-reader").apply { isDaemon = true }
    }

    fun run(command: List<String>, acceptNonzero: (String)->Boolean = {false}): String {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val task = try {
            readers.submit(Callable {
                val text = StringBuilder()
                process.inputStream.bufferedReader().use { reader ->
                    val chunk = CharArray(4096)
                    while (true) {
                        val n = reader.read(chunk)
                        if (n < 0) break
                        check(text.length + n <= maxChars) { "Diagnostic output exceeded limit" }
                        text.append(chunk, 0, n)
                    }
                }
                val result = text.toString()
                val exit=process.waitFor()
                check(exit == 0 || acceptNonzero(result)) { result.take(4096).ifBlank { "Diagnostic command failed (exit $exit)" } }
                result
            })
        } catch (error: Exception) {
            process.destroy()
            throw error
        }
        try {
            return task.get(deadlineMs, TimeUnit.MILLISECONDS)
        } catch (error: TimeoutException) {
            throw IllegalStateException("Diagnostic command timed out after $deadlineMs ms", error)
        } catch (error: ExecutionException) {
            throw IllegalStateException(error.cause?.message ?: "Diagnostic command failed", error.cause)
        } finally {
            task.cancel(true)
            process.destroy()
        }
    }

    /**
     * Bounded streaming selection. Keep a line prefix, discard its excess until
     * newline, and never treat a discarded tail as another record.
     * Extractors must use fields wholly contained in the prefix.
     */
    fun select(command:List<String>,extract:(String)->String?):String {
        val process=ProcessBuilder(command).redirectErrorStream(true).start()
        val task=try{readers.submit(Callable{
            val selected=process.inputStream.bufferedReader().use{readSelected(it,maxChars,extract)}
            check(process.waitFor()==0){"Diagnostic command failed"}
            selected
        })}catch(e:Exception){process.destroy();throw e}
        try{return task.get(deadlineMs,TimeUnit.MILLISECONDS)}
        catch(e:TimeoutException){throw IllegalStateException("Diagnostic command timed out after $deadlineMs ms",e)}
        catch(e:ExecutionException){throw IllegalStateException(e.cause?.message?:"Diagnostic command failed",e.cause)}
        finally{task.cancel(true);process.destroy()}
    }

    companion object {
        private const val MAX_LINE_PREFIX=4096
        internal fun readSelected(reader:java.io.Reader,maxChars:Int,extract:(String)->String?):String {
            val selected=StringBuilder()
            val line=StringBuilder(MAX_LINE_PREFIX)
            var total=0L
            var clipped=false
            fun flush(){
                // A clipped prefix has no real end-of-line. Add a nonnumeric
                // marker so a field cut at the limit cannot be accepted as complete.
                val value=if(clipped)line.toString()+"[line clipped]" else line.toString().trimEnd('\r')
                line.setLength(0);clipped=false
                val record=extract(value)?:return
                check(selected.length.toLong()+record.length+1<=maxChars){"Selected diagnostic output exceeded limit"}
                selected.append(record).append('\n')
            }
            val buf=CharArray(4096)
            while(true){
                val n=reader.read(buf);if(n<0)break
                total+=n;check(total<=16_000_000L){"Diagnostic stream exceeded limit"}
                for(i in 0 until n){
                    val c=buf[i]
                    if(c=='\n')flush()
                    else if(line.length<MAX_LINE_PREFIX)line.append(c)
                    else clipped=true
                }
            }
            if(line.isNotEmpty()||clipped)flush()
            return selected.toString()
        }
    }
    override fun close() { readers.shutdownNow() }
}
