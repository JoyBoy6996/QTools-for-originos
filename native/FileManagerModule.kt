package com.qtools.originos

import android.content.ClipData
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.facebook.react.bridge.*
import com.facebook.react.common.LifecycleState
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal object DaemonFileTransfer{
 // Editors receive a bounded, read-only import, never a general daemon client.
 fun copy(context:android.content.Context,path:String,out:OutputStream,limit:Long,cancel:()->Unit={}):Long=
  copy(DaemonClient(context),path,out,limit,cancel)
 fun copy(client:DaemonClient,path:String,out:OutputStream,limit:Long,cancel:()->Unit={}):Long{
  val stat=JSONObject(client.call("file.stat",JSONObject().put("path",path)))
  require(stat.getString("kind")=="file"&&stat.getBoolean("readable")){"File unavailable"}
  val size=stat.getLong("bytes");require(size in 0..limit){"File exceeds transfer limit"}
  var offset=0L;var fingerprint=""
  do{
   cancel()
   val r=JSONObject(client.call("file.chunk",JSONObject().put("path",path).put("offset",offset).put("fingerprint",fingerprint)))
   require(r.getLong("size")==size)
   val mark=r.getString("fingerprint");require(mark.isNotEmpty()&&(fingerprint.isEmpty()||fingerprint==mark)){"File changed"};fingerprint=mark
   val data=android.util.Base64.decode(r.getString("data"),android.util.Base64.NO_WRAP)
   require(data.size<=1024*1024&&offset+data.size<=size&&(data.isNotEmpty()||offset==size)){"Invalid file chunk"}
   out.write(data);offset+=data.size
  }while(offset<size)
  cancel();return offset
 }
}
class FileManagerModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
 override fun getName()="QToolsFileManager"
 @ReactMethod fun launch(appearance:String,p:Promise){
  Handler(Looper.getMainLooper()).post{
   try{
    val activity=currentActivity ?: error("Open QTools first")
    check(react.lifecycleState==LifecycleState.RESUMED){"Open QTools first"}
    FileThemeSpec.parse(appearance)
    activity.startActivity(Intent(activity,FileManagerActivity::class.java).putExtra(FileThemeSpec.EXTRA,appearance))
    p.resolve(true)
   }catch(e:Exception){p.reject("FILE_MANAGER",e)}
  }
 }
}
