package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process

/** Authorized Shizuku shell service; no arbitrary settings or command endpoint. */
class FrameEngineService(private val context:Context):IFrameEngineService.Stub(){
    private val engine by lazy{FrameEngineController(context.applicationInfo.uid)}
    override fun heartbeat(config:String,interactive:Boolean):String{
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid){"Authorized owner shell required"}
        return engine.heartbeat(config,interactive)
    }
    override fun destroy(){try{engine.close()}finally{kotlin.system.exitProcess(0)}}
}
