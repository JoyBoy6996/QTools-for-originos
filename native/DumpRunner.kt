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

    /** Bounded streaming selection: never buffer the irrelevant diagnostic history. */
    fun select(command:List<String>,keep:(String)->Boolean):String {
        val process=ProcessBuilder(command).redirectErrorStream(true).start()
        val task=try{readers.submit(Callable{
            val selected=StringBuilder();val line=StringBuilder();var total=0L
            fun flush(){
                val value=line.toString().trimEnd('\r');line.setLength(0)
                if(keep(value)){check(selected.length+value.length+1<=maxChars){"Selected diagnostic output exceeded limit"};selected.append(value).append('\n')}
            }
            process.inputStream.bufferedReader().use{r->
                val buf=CharArray(4096)
                while(true){
                    val n=r.read(buf);if(n<0)break
                    total+=n;check(total<=16_000_000L){"Diagnostic stream exceeded limit"}
                    for(i in 0 until n){val c=buf[i];if(c=='\n')flush()else{check(line.length<32768){"Diagnostic line exceeded limit"};line.append(c)}}
                }
                if(line.isNotEmpty())flush()
            }
            check(process.waitFor()==0){"Diagnostic command failed"}
            selected.toString()
        })}catch(e:Exception){process.destroy();throw e}
        try{return task.get(deadlineMs,TimeUnit.MILLISECONDS)}
        catch(e:TimeoutException){throw IllegalStateException("Diagnostic command timed out after $deadlineMs ms",e)}
        catch(e:ExecutionException){throw IllegalStateException(e.cause?.message?:"Diagnostic command failed",e.cause)}
        finally{task.cancel(true);process.destroy()}
    }
    override fun close() { readers.shutdownNow() }
}
