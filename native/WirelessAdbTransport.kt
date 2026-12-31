package com.qtools.originos

import android.content.Context
import android.os.Build
import android.provider.Settings
import io.github.muntashirakon.adb.AdbConnection
import io.github.muntashirakon.adb.android.AdbMdns
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import org.json.JSONObject

internal object WirelessAdbTransport {
    private val gate=ReentrantLock()
    @Volatile private var pendingWitness:WirelessAdbPolicy.Witness?=null
    /** Called only after WirelessWitnessProvider has verified the Binder caller is shell UID. */
    fun answerWitness(raw:String):String = checkNotNull(pendingWitness){"No active Wireless ADB verification"}
        .answer(raw,android.os.SystemClock.elapsedRealtime())
    fun developer(c:Context)=Settings.Global.getInt(c.contentResolver,Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,0)==1
    fun debugging(c:Context)=Settings.Global.getInt(c.contentResolver,"adb_wifi_enabled",0)==1
    fun supported()=Build.VERSION.SDK_INT>=30&&android.os.Process.myUid()/100000==0
    fun local(address:InetAddress?)=address!=null&&(address.isLoopbackAddress||try{NetworkInterface.getByInetAddress(address)!=null}catch(_:Exception){false})
    fun <T> exclusive(c:Context,work:()->T):T{
        check(gate.tryLock()){"Another Wireless ADB operation is active"}
        try{
            java.io.RandomAccessFile(java.io.File(c.noBackupFilesDir,"qtools-wireless-adb.lock"),"rw").use{file->
                val lock=file.channel.tryLock()?:error("Another Wireless ADB operation is active")
                try{return work()}finally{lock.release()}
            }
        }finally{gate.unlock()}
    }
    fun discover(c:Context):Int{
        val latch=CountDownLatch(1)
        val port=AtomicInteger(0)
        val discovery=AdbMdns(c,AdbMdns.SERVICE_TYPE_TLS_CONNECT){address,p->
            if(local(address)&&WirelessAdbPolicy.validPort(p)&&port.compareAndSet(0,p)){latch.countDown()}
        }
        try{discovery.start();check(latch.await(8,TimeUnit.SECONDS)){"Wireless ADB connection not discovered; reopen Wireless Debugging and retry"};return port.get()}
        finally{discovery.stop()}
    }
    private fun platformPort():Int{
        val reflected=try{Class.forName("android.os.SystemProperties").getMethod("get",String::class.java).invoke(null,"service.adb.tls.port").toString().toIntOrNull()?:0}catch(_:Exception){0}
        if(WirelessAdbPolicy.validPort(reflected))return reflected
        return try{
            val runner=DumpRunner(1000,4096)
            try{runner.run(listOf("/system/bin/getprop","service.adb.tls.port")).trim().toIntOrNull()?:0}finally{runner.close()}
        }catch(_:Exception){0}
    }
    private fun automaticPort(c:Context):Int{
        val system=platformPort()
        if(WirelessAdbPolicy.validPort(system))return system
        // Some OEMs hide service.adb.tls.port from app UIDs. A local mDNS candidate
        // may be used only after authenticating the actual shell via a Binder witness.
        val discovered=try{discover(c)}catch(_:Exception){0}
        return WirelessAdbPolicy.connectionPort(platformPort(),discovered)
    }
    private fun verifyShell(c:Context,connection:AdbConnection){
        val witness=WirelessAdbPolicy.Witness(android.os.SystemClock.elapsedRealtime()+20000)
        val nonce=witness.nonce()
        pendingWitness=witness
        try{
            val output=readResponse(connection,WirelessAdbPolicy.witnessCommand(c.packageName,nonce),null)
            val receipt=WirelessAdbPolicy.witnessReceipt(output)
            witness.verify(receipt,android.os.SystemClock.elapsedRealtime())
        }finally{
            pendingWitness=null
            nonce.fill(0)
            witness.erase()
        }
    }
    private fun verifiedConnection(c:Context,identity:WirelessAdbCredentials.Identity):AdbConnection{
        var failure:Exception?=null
        repeat(2){
            check(developer(c)&&debugging(c)){"Enable Developer Options and Wireless Debugging first"}
            var conn:AdbConnection?=null
            try{
                val port=automaticPort(c)
                val opened=AdbConnection.create(WirelessAdbPolicy.LOOPBACK,port,identity.privateKey,identity.certificate,Build.VERSION.SDK_INT)
                conn=opened
                opened.setDeviceName("QTools")
                check(opened.connect(10,TimeUnit.SECONDS,true)){"Wireless ADB connection timed out"}
                check(opened.usesTls()){"Wireless ADB TLS required; refusing a plaintext ADB connection"}
                val uid=readResponse(opened,"exec:/system/bin/id -u",null).trim()
                check(uid=="2000"){"Wireless ADB shell UID mismatch"}
                val current=platformPort()
                if(WirelessAdbPolicy.validPort(current)){
                    check(current==port){"Wireless Debugging port changed; retrying discovery"}
                }else{
                    // TLS alone cannot authenticate an mDNS-advertised server. Do not
                    // transmit the persistent Domain key until the real shell answers.
                    verifyShell(c,opened)
                    val after=platformPort()
                    check(!WirelessAdbPolicy.validPort(after)||after==port){"Wireless Debugging port changed; retrying discovery"}
                }
                check(developer(c)&&debugging(c)){"Wireless Debugging was disabled during connection"}
                return opened
            }catch(e:Exception){
                failure=e
                try{conn?.close()}catch(_:Exception){}
                if(it==0)android.os.SystemClock.sleep(350)
            }
        }
        error("Wireless ADB connection failed: "+(failure?.message?:"Could not verify the local connection").take(160))
    }
    fun <T> connected(c:Context,work:(AdbConnection)->T):T=exclusive(c){
        check(supported()&&developer(c)&&debugging(c)){"Enable Developer Options and Wireless Debugging first"}
        check(!WirelessAdbPairingService.running){"Finish or cancel pairing first"}
        val identity=WirelessAdbCredentials.load(c)?:error("Pair Wireless ADB first")
        // Retry only connection setup, never an already-submitted privileged operation.
        verifiedConnection(c,identity).use{conn->work(conn)}
    }
    private fun readResponse(connection:AdbConnection,command:String,key:ByteArray?):String{
        connection.open(command).use{stream->
            if(key!=null){stream.openOutputStream().write(key);stream.openOutputStream().flush()}
            val input=stream.openInputStream()
            val output=java.io.ByteArrayOutputStream()
            val end=android.os.SystemClock.elapsedRealtime()+20000
            while(output.size()<WirelessAdbPolicy.MAX_RESPONSE_BYTES){
                check(android.os.SystemClock.elapsedRealtime()<end){"ADB response deadline"}
                val b=input.read()
                if(b<0)break
                output.write(b)
            }
            check(output.size()<WirelessAdbPolicy.MAX_RESPONSE_BYTES){"ADB response too large"}
            return output.toString("UTF-8").trim()
        }
    }
    private fun command(c:Context,mode:String)=WirelessAdbPolicy.command(c.applicationInfo.sourceDir,QToolsAdbLauncher::class.java.name,mode)
    fun launch(c:Context,connection:AdbConnection,key:ByteArray){
        require(key.size==DaemonActivationPolicy.KEY_BYTES)
        WirelessAdbPolicy.uniqueResponse(readResponse(connection,command(c,"--launch"),key)){it==WirelessAdbPolicy.START_MARKER}
    }
    fun recover(c:Context,connection:AdbConnection):JSONObject{
        val output=readResponse(connection,command(c,"--recover"),null)
        val row=WirelessAdbPolicy.uniqueResponse(output){it.startsWith("{")&&it.endsWith("}")}
        return JSONObject(row).also{
            require(it.length()==2&&it.getInt("stopped")>=0&&it.getInt("remaining")>=0){"Invalid Domain recovery response"}
        }
    }
}
