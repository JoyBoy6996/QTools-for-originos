package com.qtools.originos

import android.os.ParcelFileDescriptor
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Typed adapter. Large APK/database data is bounded and chunked, never a file path. */
internal class DaemonPackageProxy(private val client:DaemonClient):IPackageService.Stub(){
    private fun args(pkg:String,user:Int)=JSONObject().put("pkg",pkg).put("user",user)
    override fun inventory(user:Int)=client.call("package.inventory",JSONObject().put("user",user))
    override fun inspect(pkg:String,user:Int)=client.call("package.inspect",args(pkg,user))
    override fun change(pkg:String,user:Int,action:String,acknowledgedRisk:String)=client.call("package.change",args(pkg,user).put("action",action).put("risk",acknowledgedRisk))
    override fun apkParts(pkg:String,user:Int)=client.call("package.parts",args(pkg,user))
    fun databaseRevision()=client.call("package.dbState")
    override fun copyApk(pkg:String,user:Int,part:Int,output:ParcelFileDescriptor):String{
        val info=JSONArray(apkParts(pkg,user)).getJSONObject(part)
        val expected=info.getLong("bytes")
        val name=info.getString("name")
        require(expected>0)
        val digest=MessageDigest.getInstance("SHA-256")
        var pos=0L;var modified:Long?=null
        ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(output.fileDescriptor)).use{dest->
            while(pos<expected){
                check(!Thread.currentThread().isInterrupted){"Backup cancelled"}
                val row=JSONObject(client.call("package.chunk",args(pkg,user).put("part",part).put("offset",pos)))
                require(row.getString("name")==name&&row.getLong("bytes")==expected&&row.getLong("offset")==pos){"APK changed during backup"}
                val m=row.getLong("modified")
                check(modified==null||modified==m){"APK changed during backup"};modified=m
                val b=Base64.decode(row.getString("data"),Base64.NO_WRAP)
                require(b.size in 1..1048576&&b.size.toLong()<=expected-pos){"Invalid APK chunk"}
                dest.write(b);digest.update(b);pos+=b.size
            }
        }
        check(pos==expected){"Incomplete backup"}
        return JSONObject().put("name",name).put("bytes",pos).put("sha256",DaemonWire.hex(digest.digest())).toString()
    }
    override fun loadDatabase(source:ParcelFileDescriptor,revision:String):String{
        require(Regex("[a-f0-9]{40}").matches(revision))
        val raw=ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(source.fileDescriptor)).use{src->
            val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192)
            while(true){val n=src.read(b);if(n<0)break;require(out.size()+n<=4_000_000);out.write(b,0,n)}
            out.toByteArray()
        }
        require(raw.size in 100..4_000_000)
        client.call("package.dbBegin",JSONObject().put("revision",revision).put("size",raw.size))
        var at=0
        while(at<raw.size){
            check(!Thread.currentThread().isInterrupted){"Database transfer cancelled"}
            val end=minOf(raw.size,at+32768)
            client.call("package.dbChunk",JSONObject().put("offset",at).put("data",Base64.encodeToString(raw.copyOfRange(at,end),Base64.NO_WRAP)))
            at=end
        }
        return client.call("package.dbCommit")
    }
    override fun destroy(){}
}
