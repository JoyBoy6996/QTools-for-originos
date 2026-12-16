package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process

/** Explicitly selected Shizuku fallback; fixed operations only. */
class RamMonitorService(private val context:Context):IRamMonitorService.Stub(){
    private fun authorized(){
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid&&context.applicationInfo.uid/100000==0){"Authorized owner shell required"}
        DumpRunner(1500,4096).use{check(it.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Owner profile must be active"}}
    }
    override fun processes():String{
        authorized()
        val value=RamEngine.processes()
        check(value.toByteArray().size<800000){"RAM process response exceeds Binder limit"}
        return value
    }
    override fun boost():String{authorized();return RamEngine.boost()}
    private fun withPackages(work:(PackageService)->String):String{
        authorized()
        val packages=PackageService(context)
        return try{work(packages)}finally{packages.closeForDaemon()}
    }
    override fun scan(raw:String)=withPackages{RamCleanerEngine.scan(it,raw)}
    override fun clean(raw:String)=withPackages{RamCleanerEngine.clean(it,raw)}
    override fun destroy(){kotlin.system.exitProcess(0)}
}
