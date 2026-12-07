package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process

/** Optional Shizuku provider; same restricted engine as the encrypted daemon. */
class RamMonitorService(private val context:Context):IRamMonitorService.Stub(){
    private fun authorized(){
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid){"Authorized Shizuku shell required"}
        check(context.applicationInfo.uid/100000==0){"Android owner profile required"}
    }
    override fun processes():String{authorized();return RamEngine.processes()}
    override fun boost():String{authorized();return RamEngine.boost()}
    override fun destroy(){kotlin.system.exitProcess(0)}
}
