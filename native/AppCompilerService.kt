package com.qtools.originos
import android.content.Context
import android.os.Binder
import android.os.Process
class AppCompilerService(private val context:Context):IAppCompilerService.Stub(){
    private val engine=AppCompilerEngine()
    private fun authorized(){check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid&&context.applicationInfo.uid/100000==0){"Authorized owner shell required"}}
    override fun capabilities():String{authorized();return engine.capabilities()}
    override fun inspect(pkg:String):String{authorized();return engine.inspect(pkg)}
    override fun start(id:String,pkg:String,mode:String):String{authorized();return engine.start(id,pkg,mode)}
    override fun poll(id:String):String{authorized();return engine.poll(id)}
    override fun cancel(id:String):String{authorized();return engine.cancel(id)}
    override fun destroy(){engine.close();kotlin.system.exitProcess(0)}
}
