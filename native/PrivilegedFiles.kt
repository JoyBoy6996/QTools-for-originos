// Ported from rushiranpise/Shizuku-Next @ acf26ca97515449a6d831fd1ae352090fa12d4a7 (Apache-2.0); adapted for QTools Domain.
package com.qtools.originos
import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
internal object PrivilegedFiles {
    data class Entry(val name:String,val directory:Boolean,val size:Long,val modified:Long)
    data class Listing(val entries:List<Entry>,val total:Long?,val free:Long?)
    @Volatile private var context:Context?=null
    fun initialize(c:Context){context=c.applicationContext}
    fun isAvailable()=context!=null
    internal fun call(op:String,args:JSONObject=JSONObject()):JSONObject{
        val c=context?:error("Open File Manager first")
        return try { JSONObject(DaemonClient(c).call(op,args,10000L)) }
        catch(e:Exception){throw IOException(e.message?:"Domain request failed",e)}
    }
    internal fun jobs():org.json.JSONArray {
        val c=context?:error("Open File Manager first")
        return org.json.JSONArray(DaemonClient(c).call("file.jobs",timeoutOverrideMs=5000L))
    }
    fun list(path:String):Listing{
        val out=linkedMapOf<String,Entry>();var offset=0
        var total:Long?=null;var free:Long?=null
        do{
            val page=call("file.list",JSONObject().put("path",path).put("offset",offset))
            if(offset==0){val t=page.optLong("total",-1);val f=page.optLong("free",-1);if(t>0&&f in 0..t){total=t;free=f}}
            val rows=page.getJSONArray("rows")
            for(i in 0 until rows.length()){
                val row=rows.getJSONObject(i)
                if(row.optString("kind") !in setOf("file","folder"))continue
                val name=row.getString("name")
                out[name]=Entry(name,row.getString("kind")=="folder",row.getLong("bytes"),row.getLong("modified"))
            }
            val next=page.getInt("next");require(next==-1||next>offset){"Invalid directory pagination"};offset=next
        }while(offset>=0&&offset<=50000)
        require(offset<0){"Directory exceeds listing budget"}
        return Listing(out.values.toList(),total,free)
    }
    fun mkdir(path:String){val f=File(path);call("file.create",JSONObject().put("path",f.parent?:error("Missing parent")).put("name",FileManagerPolicy.name(f.name)).put("folder",true))}
    fun rename(from:String,to:String):Boolean {
        require(File(from).parent==File(to).parent)
        call("file.rename",JSONObject().put("path",from).put("name",FileManagerPolicy.name(File(to).name)));return true
    }
    fun readHead(path:String,length:Int):ByteArray{
        val stat=call("file.stat",JSONObject().put("path",path))
        require(stat.getString("kind")=="file"&&stat.getBoolean("readable"))
        val size=stat.getLong("bytes")
        return DomainFileProvider.read(context?:error("Open File Manager first"),path,stat.getString("fingerprint"),size,0L,minOf(length.toLong(),size).toInt())
    }
}
