package com.qtools.originos

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A tool-owned binding. Never shares the FPS checkpoint or metrics executors. */
internal class ToolsAccess<T>(private val context:Context,clazz:Class<*>,tag:String,private val cast:(IBinder)->T){
    private val main=Handler(Looper.getMainLooper())
    private val args=Shizuku.UserServiceArgs(ComponentName(context.packageName,clazz.name)).tag(tag).processNameSuffix(tag).daemon(false).version(1)
    @Volatile private var remote:T?=null
    @Volatile private var binder:IBinder?=null
    @Volatile private var closed=false
    private var connection:ServiceConnection?=null
    private var waiter:CountDownLatch?=null
    private val idle=Runnable{release()}
    private fun authorized()=try{Shizuku.pingBinder()&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED&&Shizuku.getUid()==2000}catch(_:Exception){false}
    private fun release(){
        main.removeCallbacks(idle);val old=connection;connection=null;remote=null;binder=null
        waiter?.countDown();waiter=null
        if(old!=null)try{Shizuku.unbindUserService(args,old,true)}catch(_:Exception){}
    }
    /** Only on a background worker; caller must use one serial worker per binding. */
    fun get():T{
        check(!closed&&authorized()){"Connect and authorize Shizuku through wireless debugging"}
        val latch=CountDownLatch(1)
        main.post{
            main.removeCallbacks(idle)
            if(closed||!authorized()){release();latch.countDown();return@post}
            if(binder?.isBinderAlive==true&&remote!=null){latch.countDown();return@post}
            release();waiter=latch
            val c=object:ServiceConnection{
                override fun onServiceConnected(name:ComponentName,b:IBinder){if(connection!==this||closed)return;binder=b;remote=cast(b);waiter?.countDown();waiter=null}
                override fun onServiceDisconnected(name:ComponentName){if(connection===this){remote=null;binder=null;waiter?.countDown();waiter=null}}
            }
            connection=c
            try{Shizuku.bindUserService(args,c)}catch(_:Exception){release();latch.countDown()}
        }
        if(!latch.await(7,TimeUnit.SECONDS)){main.post{release()};error("Shizuku tool connection timed out")}
        return remote?:error("Shizuku tool service unavailable")
    }
    fun idleAfter(ms:Long=12000){main.post{main.removeCallbacks(idle);if(!closed)main.postDelayed(idle,ms)}}
    fun disconnect(){main.post{release()}}
    /** Worker-only: wait until the unbind request has actually been issued on main. */
    fun disconnectAndWait(){
        val done=CountDownLatch(1)
        check(main.post{try{release()}finally{done.countDown()}}){"Could not release activation service"}
        check(done.await(3,TimeUnit.SECONDS)){"Activation service release timed out"}
    }
    fun close(){closed=true;main.post{release()}}
}
