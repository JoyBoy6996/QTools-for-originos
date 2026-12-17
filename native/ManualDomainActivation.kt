package com.qtools.originos

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import org.json.JSONObject

/** Engine-owned, in-memory authorization; a process death invalidates all tickets.
 * The existing privilege mutation gate is held only during a claimed activation.
 */
internal object ManualDomainActivation {
    private val handler=Handler(Looper.getMainLooper())
    private var ticket:ManualActivationPolicy.Ticket?=null
    private var receipt:ByteArray?=null
    private var gateHeld=false
    private var deadline=0L
    private var phase="idle"
    private var ticketMode:String?=null
    private var message=""
    private var generation=0L
    private var timer:Runnable?=null
    private fun now()=SystemClock.elapsedRealtime()
    private fun checkEngine(c:Context){check(QpeProcess.isEngine(c)&&Process.myUid()/100000==0){"Android owner profile required"}}
    private fun finish(next:String,description:String){
        generation++
        timer?.let{handler.removeCallbacks(it)};timer=null
        ticket?.erase();ticket=null
        receipt?.fill(0);receipt=null
        if(gateHeld){gateHeld=false;DaemonProvider.endGame()}
        deadline=0L;phase=next;message=description;ticketMode=null
    }
    private fun expire(){
        if(deadline>0&&now()>=deadline){
            finish("expired",if(phase=="activating")"Activation timed out. Check Domain status before retrying." else "Command expired. Copy a new command.")
        }
    }
    private fun schedule(duration:Long){
        timer?.let{handler.removeCallbacks(it)}
        deadline=now()+duration;val id=++generation
        timer=Runnable{
            Thread({synchronized(this){if(id==generation)expire()}},"qtools-command-expiry").apply{isDaemon=true;start()}
        }.also{handler.postDelayed(it,duration)}
    }
    @Synchronized fun prepare(c:Context,mode:String):String{
        checkEngine(c);expire()
        check(android.os.Build.VERSION.SDK_INT>=26){"Command activation requires Android 8+"}
        check(ManualActivationPolicy.validMode(mode)){"Choose an activation method"}
        check(receipt==null){"Command activation already in progress"}
        check(OverlayRuntime.reading?.active!=true){"Stop FPS monitoring before activating"}
        ticket?.erase()
        val token=DaemonWire.random()
        try{
            val command=ManualActivationPolicy.command(mode,token,QToolsAdbLauncher::class.java.name)
            phase="waiting";ticketMode=mode;message="Run the copied command within 3 minutes."
            schedule(ManualActivationPolicy.TICKET_MS)
            ticket=ManualActivationPolicy.Ticket(token.copyOf(),deadline)
            return command
        }finally{token.fill(0)}
    }
    @Synchronized fun status():JSONObject{
        expire()
        return JSONObject().put("phase",phase).put("message",message)
            .put("remainingMs",(deadline-now()).coerceAtLeast(0)).put("mode",ticketMode?:JSONObject.NULL)
    }
    @Synchronized fun invalidatePending(c:Context){
        checkEngine(c);expire()
        if(phase=="waiting")finish("idle","Command cancelled")
    }
    @Synchronized fun cancel(c:Context):String{
        checkEngine(c);expire()
        check(receipt==null){"Activation is already in progress"}
        finish("idle","Command cancelled")
        return "Command cancelled"
    }
    @Synchronized fun claim(c:Context,arg:String):String{
        checkEngine(c);expire()
        val parts=arg.split(':')
        if(parts.size!=2)ManualActivationPolicy.failure("ticket_invalid")
        val clientNonce=ManualActivationPolicy.stage("ticket_invalid"){ManualActivationPolicy.hex(parts[0],32)}
        val proof=ManualActivationPolicy.stage("ticket_invalid"){ManualActivationPolicy.hex(parts[1],32)}
        val token=try{ManualActivationPolicy.stage("ticket_invalid"){checkNotNull(ticket).take(now(),clientNonce,proof)}}
            catch(e:Exception){clientNonce.fill(0);proof.fill(0);throw e}
        ticket=null
        try{
            // The ticket is consumed before any attempt to issue a credential.
            ManualActivationPolicy.stage("busy"){DaemonProvider.beginGame();gateHeld=true}
            receipt=DaemonWire.random()
            phase="activating";message="Verifying Domain…";schedule(ManualActivationPolicy.CLAIM_MS)
            if(OverlayRuntime.reading?.active==true)ManualActivationPolicy.failure("monitoring")
            val client=DaemonClient(c)
            val existing=try{client.status(2500)}catch(_:DaemonUpdatePending){ManualActivationPolicy.failure("update_pending")}catch(_:Exception){null}
            if(existing?.optBoolean("monitoring")==true)ManualActivationPolicy.failure("monitoring")
            if(now()>=deadline)ManualActivationPolicy.failure("ticket_invalid")
            val key=if(existing==null)ManualActivationPolicy.stage("key_failed"){DaemonKey.getOrCreate(c)} else ByteArray(32)
            val payload=ByteArray(ManualActivationPolicy.PAYLOAD_BYTES)
            try{
                key.copyInto(payload,0);checkNotNull(receipt).copyInto(payload,32)
                payload[64]=if(existing!=null)1 else 0
                val serverNonce=DaemonWire.random()
                return DaemonWire.hex(serverNonce+DaemonWire.seal(token,"response",serverNonce,clientNonce,payload))
            }finally{key.fill(0);payload.fill(0)}
        }catch(e:Exception){
            val safe=e as? ManualActivationPolicy.Failure?:ManualActivationPolicy.Failure("internal_error")
            finish("failed",safe.message.orEmpty())
            throw safe
        }finally{token.fill(0);clientNonce.fill(0);proof.fill(0)}
    }
    private fun verifyReceipt(raw:String){
        expire();val supplied=ManualActivationPolicy.stage("receipt_invalid"){ManualActivationPolicy.hex(raw,32)}
        try{if(receipt?.let{DaemonWire.equal(it,supplied)}!=true)ManualActivationPolicy.failure("receipt_invalid")}
        finally{supplied.fill(0)}
    }
    @Synchronized fun complete(c:Context,arg:String):String{
        checkEngine(c);verifyReceipt(arg)
        try{
            val end=minOf(deadline,now()+DaemonActivationPolicy.START_TIMEOUT_MS)
            val client=DaemonClient(c)
            var verified:JSONObject?=null
            while(now()<end){
                val remaining=end-now();if(remaining<=0)break
                verified=try{client.status(minOf(2500L,remaining))}catch(_:Exception){null}
                if(verified!=null)break
                Thread.sleep(minOf(350L,(end-now()).coerceAtLeast(0L)))
            }
            check(verified!=null&&verified.optBoolean("monitoring")!=true&&now()<deadline){"Domain did not authenticate"}
            DaemonProvider.selectActivated(c)
            finish("active","Domain activated. Opening QTools.")
            return "active"
        }catch(e:Exception){
            val safe=ManualActivationPolicy.Failure("verify_failed")
            finish("failed",safe.message.orEmpty())
            throw safe
        }
    }
    @Synchronized fun abort(c:Context,arg:String):String{
        checkEngine(c);verifyReceipt(arg)
        finish("failed","Command did not finish. Check Domain status before retrying.")
        return "aborted"
    }
}

/** Explicit shell-only Binder surface. No filesystem, command execution or generic RPC.
 * Manifest permission is defense-in-depth; every call requires the actual shell UID.
 */
class ManualActivationProvider:ContentProvider(){
    override fun onCreate()=true
    override fun call(method:String,arg:String?,extras:Bundle?):Bundle{
        check(Binder.getCallingUid()==2000){"ADB shell UID required"}
        val c=requireNotNull(context).applicationContext
        check(method in setOf("claim","complete","abort","verifyWireless")&&(extras==null||extras.isEmpty)){"Unsupported activation request"}
        val request=requireNotNull(arg)
        val identity=Binder.clearCallingIdentity()
        return try{
            when(method){
                "claim"->Bundle().apply{putString("payload",ManualDomainActivation.claim(c,request))}
                "complete"->Bundle().apply{putString("status",ManualDomainActivation.complete(c,request))}
                "abort"->Bundle().apply{putString("status",ManualDomainActivation.abort(c,request))}
                "verifyWireless"->Bundle().apply{putString("status",WirelessAdbTransport.answerWitness(request))}
                else->error("Unsupported activation request")
            }
        }catch(e:Exception){
            if(method=="verifyWireless")throw e
            // Narrow typed failure reply only, never exception text or credentials.
            Bundle().apply{putString("status",(e as? ManualActivationPolicy.Failure)?.code?:"internal_error")}
        }finally{Binder.restoreCallingIdentity(identity)}
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=throw UnsupportedOperationException()
    override fun getType(uri:Uri):String?=null
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
