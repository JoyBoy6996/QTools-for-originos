package com.qtools.originos
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.*
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import org.json.JSONObject
import java.io.FileNotFoundException
import java.util.UUID

/** Read-only, exact-URI grants. Never exposes raw paths to external callers. */
class DomainFileProvider:ContentProvider(){
    private data class Grant(val path:String,val name:String,val mark:String,val size:Long,val expires:Long)
    companion object{
        private val grants=linkedMapOf<String,Grant>()
        private val callbackHandler by lazy { Handler(HandlerThread("qtools-file-read").apply{start()}.looper) }
        internal fun issue(context:Context,path:String):Uri{
            require(Build.VERSION.SDK_INT>=26){"Seekable viewing requires Android 8+"}
            val stat=JSONObject(DaemonClient(context).call("file.stat",JSONObject().put("path",path),5000L))
            require(stat.getString("kind")=="file"&&stat.getBoolean("readable")){"File is not readable"}
            val id=UUID.randomUUID().toString()
            val name=stat.getString("name")
            synchronized(grants){
                val now=SystemClock.elapsedRealtime()
                grants.entries.removeAll{it.value.expires<=now}
                require(grants.size<64){"Too many active file grants"}
                grants[id]=Grant(path,name,stat.getString("fingerprint"),stat.getLong("bytes"),now+30*60*1000L)
            }
            return Uri.Builder().scheme("content").authority(context.packageName+".files").appendPath(id).appendPath(name).build()
        }
        internal fun read(context:Context,path:String,mark:String,size:Long,offset:Long,length:Int):ByteArray{
            require(offset in 0..size&&length in 0..1024*1024)
            val raw=JSONObject(DaemonClient(context).call("file.chunk",JSONObject().put("path",path).put("fingerprint",mark).put("offset",offset).put("length",length),10000L))
            require(raw.getString("fingerprint")==mark&&raw.getLong("size")==size){"File changed"}
            val data=android.util.Base64.decode(raw.getString("data"),android.util.Base64.NO_WRAP)
            require(data.size==minOf(length.toLong(),size-offset).toInt()){"Invalid read length"}
            return data
        }
    }
    private fun grant(uri:Uri):Grant{
        val parts=uri.pathSegments
        if(parts.size!=2)throw FileNotFoundException("Invalid file grant")
        return synchronized(grants){grants[parts[0]]?.takeIf{it.name==parts[1]&&it.expires>SystemClock.elapsedRealtime()}}
            ?:throw FileNotFoundException("File grant expired; reopen it from QTools")
    }
    override fun onCreate()=true
    override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor{
        if(mode!="r"||Build.VERSION.SDK_INT<26)throw FileNotFoundException("Read-only viewing requires Android 8+")
        val g=grant(uri);val c=context?:throw FileNotFoundException("Provider unavailable")
        val storage=c.getSystemService(StorageManager::class.java)?:throw FileNotFoundException("Storage unavailable")
        return storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY,object:ProxyFileDescriptorCallback(){
            override fun onGetSize()=g.size
            override fun onRead(offset:Long,size:Int,data:ByteArray):Int{
                try{
                    if(offset>=g.size)return 0
                    val count=minOf(size,data.size,1024*1024)
                    val bytes=read(c,g.path,g.mark,g.size,offset,count)
                    bytes.copyInto(data);return bytes.size
                }catch(_:Exception){throw ErrnoException("read",OsConstants.EIO)}
            }
            override fun onRelease(){}
        },callbackHandler)
    }
    override fun getType(uri:Uri):String=mimeOf(grant(uri).name)
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor{
        val g=grant(uri);val columns=projection?.map{it}?.toTypedArray()?:arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        return MatrixCursor(columns).apply{addRow(columns.map{when(it){OpenableColumns.DISPLAY_NAME->g.name;OpenableColumns.SIZE->g.size;else->null}})}
    }
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException("Read only")
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException("Read only")
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException("Read only")
}
