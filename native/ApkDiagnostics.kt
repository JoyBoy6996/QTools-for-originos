package com.qtools.originos

/** Collect independent check failures without suppressing cancellation or fatal VM errors. */
internal class ApkDiagnostics(private val cancel:()->Unit){
 data class Check(val name:String,val status:String,val detail:String)
 private val results=mutableListOf<Check>()
 val checks:List<Check> get()=results.toList()
 val blocked:Boolean get()=results.any{it.status=="blocked"}
 fun <T> run(name:String,work:()->T):T?{
  cancel()
  return try{
   val result=work()
   cancel()
   results.add(Check(name,"passed","Check completed"))
   result
  }catch(e:Exception){
   cancel()
   if(e is java.util.concurrent.CancellationException||e is InterruptedException)throw e
   results.add(Check(name,"blocked",(e.message?:e.javaClass.simpleName).take(1000)))
   null
  }
 }
 fun skip(name:String,reason:String){results.add(Check(name,"skipped",reason.take(1000)))}
}
