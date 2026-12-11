package com.qtools.originos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class FrameEngineBootReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action!=Intent.ACTION_BOOT_COMPLETED)return
        runCatching{FrameEngineRuntime.onBoot(context.applicationContext)}
    }
}
