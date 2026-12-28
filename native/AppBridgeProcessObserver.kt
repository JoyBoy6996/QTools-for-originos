package com.qtools.originos

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional event source for selected clients. Discover the actual hidden
 * interface and transaction IDs on this Android version; do not guess them.
 * No package permissions are granted here. If the OS rejects registration,
 * the Bridge continues using its bounded process-scan fallback.
 */
internal class AppBridgeProcessObserver private constructor(
    private val manager:Any,
    private val registrations:List<Registration>,
    val mode:String
):AutoCloseable {
    private data class Registration(val unregister:Method,val observer:Any,val enabled:AtomicBoolean)
    override fun close(){
        registrations.forEach{it.enabled.set(false)}
        registrations.forEach{runCatching{it.unregister.invoke(manager,it.observer)}}
    }
    companion object {
        private const val PROCESS_DESCRIPTOR="android.app.IProcessObserver"
        private const val UID_DESCRIPTOR="android.app.IUidObserver"
        private const val SYSTEM_SERVER_UID=1000
        fun open(onStart:(Int,Int)->Unit):AppBridgeProcessObserver? {
            check(Process.myUid()==2000)
            return runCatching {
                check(HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityManager;","Landroid/app/IActivityManager;","Landroid/app/IProcessObserver","Landroid/app/IUidObserver"))
                val amClass=Class.forName("android.app.ActivityManager")
                val am=checkNotNull(amClass.getDeclaredMethod("getService").apply{isAccessible=true}.invoke(null))
                val amType=Class.forName("android.app.IActivityManager")
                val registrations=ArrayList<Registration>()
                var processStarted=false
                runCatching {
                    val type=Class.forName(PROCESS_DESCRIPTOR)
                    val stub=Class.forName(PROCESS_DESCRIPTOR+"\$Stub")
                    val started=transaction(stub,"onProcessStarted")
                    val foreground=transaction(stub,"onForegroundActivitiesChanged")
                    check(started!=null||foreground!=null)
                    val enabled=AtomicBoolean(true)
                    val binder=object:Binder(){
                        init{attachInterface(null,PROCESS_DESCRIPTOR)}
                        override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
                            if(code==IBinder.INTERFACE_TRANSACTION)return super.onTransact(code,data,reply,flags)
                            if(!enabled.get()||Binder.getCallingUid()!=SYSTEM_SERVER_UID)return false
                            if(code!=started&&code!=foreground)return super.onTransact(code,data,reply,flags)
                            data.enforceInterface(PROCESS_DESCRIPTOR)
                            val pid=data.readInt()
                            val uid=data.readInt()
                            if(code==started||data.readInt()!=0)onStart(uid,pid)
                            return true
                        }
                    }
                    val observer=checkNotNull(stub.getMethod("asInterface",IBinder::class.java).invoke(null,binder))
                    val register=amType.getMethod("registerProcessObserver",type)
                    val unregister=amType.getMethod("unregisterProcessObserver",type)
                    register.invoke(am,observer)
                    registrations.add(Registration(unregister,observer,enabled))
                    processStarted=started!=null
                }
                runCatching {
                    val type=Class.forName(UID_DESCRIPTOR)
                    val stub=Class.forName(UID_DESCRIPTOR+"\$Stub")
                    val active=checkNotNull(transaction(stub,"onUidActive"))
                    val mask=amClass.getDeclaredField("UID_OBSERVER_ACTIVE").apply{isAccessible=true}.getInt(null)
                    val enabled=AtomicBoolean(true)
                    val binder=object:Binder(){
                        init{attachInterface(null,UID_DESCRIPTOR)}
                        override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
                            if(code==IBinder.INTERFACE_TRANSACTION)return super.onTransact(code,data,reply,flags)
                            if(!enabled.get()||Binder.getCallingUid()!=SYSTEM_SERVER_UID)return false
                            if(code!=active)return super.onTransact(code,data,reply,flags)
                            data.enforceInterface(UID_DESCRIPTOR)
                            onStart(data.readInt(),-1)
                            return true
                        }
                    }
                    val observer=checkNotNull(stub.getMethod("asInterface",IBinder::class.java).invoke(null,binder))
                    val register=amType.getMethod("registerUidObserver",type,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,String::class.java)
                    val unregister=amType.getMethod("unregisterUidObserver",type)
                    register.invoke(am,observer,mask,-1,"com.android.shell")
                    registrations.add(Registration(unregister,observer,enabled))
                }
                if(registrations.isEmpty())null
                else AppBridgeProcessObserver(am,registrations,if(processStarted)"process_start" else "activity_or_uid")
            }.getOrNull()
        }
        private fun transaction(stub:Class<*>,name:String):Int?=runCatching{
            stub.getDeclaredField("TRANSACTION_"+name).apply{isAccessible=true}.getInt(null)
        }.getOrNull()
    }
}
