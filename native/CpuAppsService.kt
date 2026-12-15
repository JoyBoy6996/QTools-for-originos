package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process

class CpuAppsService(private val context:Context):ICpuAppsService.Stub(){
    override fun readApps():String{
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid){"Authorized Shizuku shell required"}
        check(context.applicationInfo.uid/100000==0){"Android owner profile required"}
        return CpuAppsEngine.read()
    }
    override fun destroy(){kotlin.system.exitProcess(0)}
}
