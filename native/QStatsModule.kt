package com.qstats.originos
import com.facebook.react.bridge.*
import rikka.shizuku.Shizuku
import android.content.pm.PackageManager
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

class QStatsModule(private val context: ReactApplicationContext): ReactContextBaseJavaModule(context) {
 private val main = Handler(Looper.getMainLooper())
 private val worker = Executors.newSingleThreadExecutor()
 private var service: IQStatsService? = null
 private var pending: Promise? = null
 private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, QStatsService::class.java.name)).daemon(false).processNameSuffix("qstats").version(1)
 private val connection = object: ServiceConnection {
  override fun onServiceConnected(name: ComponentName, binder: IBinder) {
   service = IQStatsService.Stub.asInterface(binder)
   val p = pending
   pending = null
   if (p != null) read(p)
  }
  override fun onServiceDisconnected(name: ComponentName) {
   service = null
   pending?.reject("DISCONNECTED","Shizuku service disconnected")
   pending = null
  }
 }
 override fun getName() = "QStats"
 @ReactMethod fun status(p: Promise) {
  try { p.resolve(if (!Shizuku.pingBinder()) "Shizuku not running" else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) "Shizuku connected and authorized" else "Shizuku connected; permission required") }
  catch(e: Exception) { p.reject("SHIZUKU",e) }
 }
 @ReactMethod fun authorize(p: Promise) {
  try {
   if (!Shizuku.pingBinder()) { p.reject("OFFLINE","Start Shizuku first"); return }
   if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {p.resolve("Already authorized");return}
   Shizuku.requestPermission(101)
   p.resolve("Permission requested. Grant access, then check status.")
  } catch(e: Exception) {p.reject("PERMISSION",e)}
 }
 private fun read(p: Promise) {
  val remote = service
  worker.execute { try { p.resolve(requireNotNull(remote).layers()) } catch(e: Exception) { p.reject("DUMP_FAILED",e) } }
 }
 @ReactMethod fun layers(p: Promise) {
  main.post {
   try {
    check(Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) { "Start Shizuku and grant permission first" }
    if (service?.asBinder()?.isBinderAlive == true) { read(p); return@post }
    if (pending != null) { p.reject("BUSY","Connection pending"); return@post }
    pending = p
    Shizuku.bindUserService(args, connection)
    main.postDelayed({ if (pending === p) { pending = null; p.reject("TIMEOUT","Service connection timed out") } }, 10000)
   } catch(e: Exception) { pending = null; p.reject("BIND_FAILED",e) }
  }
 }
 override fun invalidate() {
  main.post { try { Shizuku.unbindUserService(args, connection, true) } catch(_: Exception) {} ; service = null; pending?.reject("CLOSED","Module closed"); pending = null }
  worker.shutdownNow()
  super.invalidate()
 }
}
