package com.qtools.originos

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.IBinder
import android.os.Parcel
import android.util.AtomicFile
import android.view.Display
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Direct app-UID Vivo RMS adapter. Wire format from forcehz, credited in assets/licenses. */
internal object RmsController {
    private const val TX_RELEASE=24
    private const val TX_GET=26
    private const val TX_ACQUIRE_V2=31
    private const val FLAGS=14
    private const val PRIORITY=-1
    val worker=Executors.newSingleThreadExecutor()
    val busy=AtomicBoolean(false)
    private fun lookup():IBinder? {
        fun get()=Class.forName("android.os.ServiceManager").getMethod("getService",String::class.java).invoke(null,"rms") as? IBinder
        return try{get()?.takeIf{it.isBinderAlive}}catch(_:ReflectiveOperationException){
            // Existing dependency; only exempt the ServiceManager class if needed.
            try{if(HiddenApiBypass.addHiddenApiExemptions("Landroid/os/ServiceManager;"))get()?.takeIf{it.isBinderAlive}else null}catch(_:Exception){null}catch(_:LinkageError){null}
        }catch(_:Exception){null}catch(_:LinkageError){null}
    }
    private class RmsVotes(private val service:IBinder):RefreshRatePolicy.Votes {
        override fun acquire(handle:Long,rate:Int):Boolean{
            val data=Parcel.obtain()
            return try{
                data.writeLong(handle)
                data.writeString("FixRate")
                data.writeString("VivoHz")
                data.writeInt(-1) // all displays, as in forcehz
                data.writeInt(0)  // resolution
                data.writeInt(rate)
                data.writeInt(0)  // DFps
                data.writeInt(0)  // config bits
                data.writeInt(0)  // states
                data.writeInt(PRIORITY)
                data.writeInt(0)  // duration
                data.writeInt(0)  // caller
                data.writeInt(0)  // client
                data.writeInt(FLAGS)
                data.writeInt(0)  // arg1
                data.writeInt(0)  // arg2
                service.transact(TX_ACQUIRE_V2,data,null,IBinder.FLAG_ONEWAY)
            }catch(_:Exception){false}finally{data.recycle()}
        }
        override fun release(handle:Long):Boolean{
            val data=Parcel.obtain()
            return try{data.writeInt(0);data.writeLong(handle);service.transact(TX_RELEASE,data,null,IBinder.FLAG_ONEWAY)}
            catch(_:Exception){false}finally{data.recycle()}
        }
        fun current():Double?{
            val data=Parcel.obtain();val reply=Parcel.obtain()
            return try{
                if(!service.transact(TX_GET,data,reply,0))null else {
                    reply.readException()
                    reply.readFloat().toDouble().takeIf{it.isFinite()&&it>0&&it<=1000}
                }
            }catch(_:Exception){null}finally{data.recycle();reply.recycle()}
        }
    }
    private class Journal(context:Context):RefreshRatePolicy.Store{
        private val path=File(context.noBackupFilesDir,"refresh-rate-votes.json")
        private val file=AtomicFile(path)
        fun exists()=path.exists()||File(path.path+".bak").exists()
        fun load():RefreshRatePolicy.State{
            if(!exists()){
                // Stable per-install positive handles, different from forcehz's fixed pair.
                val a=100000000L+SecureRandom().nextInt(800000000).toLong()*2L
                val state=RefreshRatePolicy.State(a,a+1)
                save(state);return state
            }
            val j=JSONObject(file.readFully().toString(Charsets.UTF_8))
            val a=j.getLong("a");val b=j.getLong("b");val rate=j.getInt("selected");val index=j.getInt("index");val pending=j.getString("pending")
            check(a>=100000000L&&a<1700000000L&&b==a+1&&index in 0..1&&(rate==0||rate in RefreshRatePolicy.requests)&&pending in listOf("","apply","cleanup","reset")){"Invalid refresh-rate journal; do not delete it while votes may exist"}
            return RefreshRatePolicy.State(a,b,rate,index,j.getBoolean("boot"),pending,j.getString("message"))
        }
        override fun save(state:RefreshRatePolicy.State){
            val data=JSONObject().put("a",state.handleA).put("b",state.handleB).put("selected",state.selected)
                .put("index",state.index).put("boot",state.boot).put("pending",state.pending).put("message",state.message)
            val out=file.startWrite()
            try{out.write(data.toString().toByteArray(Charsets.UTF_8));file.finishWrite(out)}
            catch(e:Exception){file.failWrite(out);throw e}
            check(exists()&&load()==state){"Refresh-rate journal verification failed"}
        }
    }
    @Suppress("DEPRECATION")
    private fun modes(context:Context):List<Double>{
        return try{
            val display=context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            display?.supportedModes?.map{it.refreshRate.toDouble()}?.filter{it.isFinite()&&it>0}?.distinct()?.sorted()?:emptyList()
        }catch(_:Exception){emptyList()}
    }
    private fun status(context:Context,state:RefreshRatePolicy.State):String{
        val service=lookup();val active=service?.let{RmsVotes(it).current()}
        val hardware=modes(context)
        return JSONObject().put("service",service!=null).put("compatible",active!=null)
            .put("active",active?:JSONObject.NULL).put("supported",org.json.JSONArray(RefreshRatePolicy.supported(hardware)))
            .put("hardwareModes",org.json.JSONArray(hardware)).put("selected",state.selected)
            .put("boot",state.boot).put("pending",state.pending).put("message",state.message).toString()
    }
    fun status(context:Context)=status(context,Journal(context).load())
    fun apply(context:Context,rate:Int):String{
        val journal=Journal(context);val state=journal.load()
        val allowed=RefreshRatePolicy.supported(modes(context))
        require(rate in allowed){"Requested rate is not supported by the detected display"}
        check(state.pending.isEmpty()){"Reset QTools votes before applying a new request"}
        val service=lookup()?:error("Vivo RMS unavailable")
        val votes=RmsVotes(service)
        check(votes.current()!=null){"RMS read protocol unavailable; no vote sent"}
        return status(context,RefreshRatePolicy.apply(state,rate,allowed,journal,votes))
    }
    fun reset(context:Context):String{
        val journal=Journal(context);val state=journal.load()
        if(state.selected==0&&state.pending.isEmpty())return status(context,state)
        val service=lookup()?:error("Vivo RMS unavailable; pending vote cannot be reset")
        // Recovery is still offered if the read protocol fails after an OTA.
        return status(context,RefreshRatePolicy.reset(state,journal,RmsVotes(service)))
    }
    fun setBoot(context:Context,enabled:Boolean):String{
        val journal=Journal(context);val state=journal.load()
        check(!enabled||state.pending.isEmpty()){"Reset pending votes before enabling boot restoration"}
        val next=state.copy(boot=enabled)
        journal.save(next);return status(context,next)
    }
    fun restoreOnBoot(context:Context){
        val journal=Journal(context)
        if(!journal.exists())return
        val state=journal.load()
        if(!RefreshRatePolicy.bootEligible(state))return
        try{apply(context,state.selected)}
        catch(e:Exception){
            val current=journal.load()
            journal.save(current.copy(message="Boot restoration failed: "+(e.message?:e.javaClass.simpleName).take(180)))
        }
    }
}
