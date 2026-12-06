package com.qstats.originos

import com.facebook.react.bridge.*
import rikka.shizuku.Shizuku
import android.content.pm.PackageManager

class QStatsModule(context: ReactApplicationContext): ReactContextBaseJavaModule(context) {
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
 @ReactMethod fun layers(p: Promise) {
  p.reject("NOT_IMPLEMENTED","Privileged UserService transport is pending")
 }
}
