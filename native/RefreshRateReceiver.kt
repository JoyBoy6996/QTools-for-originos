package com.qtools.originos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Only the system boot event; no exported component or repeated/background enforcement. */
class RefreshRateReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action!=Intent.ACTION_BOOT_COMPLETED)return
        if(!RmsController.busy.compareAndSet(false,true))return
        val pending=goAsync()
        val app=context.applicationContext
        try{RmsController.worker.execute{
            try{RmsController.restoreOnBoot(app)}
            catch(e:Exception){Log.w("QToolsRefreshRate","Boot restoration failed",e)}
            catch(e:LinkageError){Log.w("QToolsRefreshRate","RMS unavailable",e)}
            finally{RmsController.busy.set(false);pending.finish()}
        }}catch(e:Exception){RmsController.busy.set(false);pending.finish();Log.w("QToolsRefreshRate","Unable to schedule boot restore",e)}
    }
}
