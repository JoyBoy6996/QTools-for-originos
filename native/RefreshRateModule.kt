package com.qtools.originos

import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState

/** Independent worker: does not share the FPS sampler, Shizuku or package tools. */
class RefreshRateModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsRefreshRate"
    private val app=react.applicationContext
    private fun submit(p:Promise,mutation:Boolean=false,work:()->String){
        if(!RmsController.busy.compareAndSet(false,true)){p.reject("BUSY","Refresh-rate operation in progress");return}
        try{RmsController.worker.execute{
            var result:String?=null;var failure:Throwable?=null
            try{
                if(mutation)check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open QTools in the foreground"}
                result=work()
            }catch(e:Exception){failure=e}catch(e:LinkageError){failure=e}
            finally{RmsController.busy.set(false)}
            if(failure!=null)p.reject("REFRESH_RATE",failure.message?:failure.javaClass.simpleName,failure)else p.resolve(result)
        }}catch(e:Exception){RmsController.busy.set(false);p.reject("REFRESH_RATE",e)}
    }
    @ReactMethod fun status(p:Promise)=submit(p){RmsController.status(app)}
    @ReactMethod fun apply(rate:Double,p:Promise)=submit(p,true){
        require(rate.isFinite()&&rate in 60.0..144.0&&rate==rate.toInt().toDouble()){"Invalid refresh rate"}
        RmsController.apply(app,rate.toInt())
    }
    @ReactMethod fun reset(p:Promise)=submit(p,true){RmsController.reset(app)}
    @ReactMethod fun setRestoreOnBoot(enabled:Boolean,p:Promise)=submit(p,true){RmsController.setBoot(app,enabled)}
}
