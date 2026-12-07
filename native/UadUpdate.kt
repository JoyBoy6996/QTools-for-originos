package com.qtools.originos

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.security.MessageDigest

/** Explicit manual update, fixed upstream, exact commit, Git blob integrity and schema validation. */
internal object UadUpdate{
    private const val REPO="Universal-Debloater-Alliance/universal-android-debloater-next-generation"
    private const val PATH="resources/assets/uad_lists.json"
    private fun bytes(url:String,limit:Int):ByteArray{
        val conn=URL(url).openConnection() as HttpsURLConnection
        conn.instanceFollowRedirects=false;conn.connectTimeout=12000;conn.readTimeout=15000
        conn.setRequestProperty("User-Agent","QTools-UAD-database");conn.setRequestProperty("Accept","application/vnd.github+json")
        try{
            check(conn.responseCode==200){"Upstream returned HTTP "+conn.responseCode}
            require(conn.contentLengthLong<=limit){"Database response too large"}
            return conn.inputStream.use{src->val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192);while(true){val n=src.read(b);if(n<0)break;require(out.size()+n<=limit){"Database response too large"};out.write(b,0,n)};out.toByteArray()}
        }finally{conn.disconnect()}
    }
    fun prefs(c:Context)=c.getSharedPreferences("qtools_tools",Context.MODE_PRIVATE)
    fun revision(c:Context)=prefs(c).getString("uadRevision",null)?.takeIf{Regex("[a-f0-9]{40}").matches(it)}
    fun file(c:Context,revision:String)=File(c.filesDir,"uad_"+revision+".json")
    fun fetch(c:Context):Pair<String,File>{
        val commit=JSONObject(String(bytes("https://api.github.com/repos/"+REPO+"/git/ref/heads/main",100_000),Charsets.UTF_8)).getJSONObject("object").getString("sha")
        require(Regex("[a-f0-9]{40}").matches(commit))
        val meta=JSONObject(String(bytes("https://api.github.com/repos/"+REPO+"/contents/"+PATH+"?ref="+commit,3_500_000),Charsets.UTF_8))
        val sha=meta.getString("sha");require(Regex("[a-f0-9]{40}").matches(sha))
        val data=bytes("https://raw.githubusercontent.com/"+REPO+"/"+commit+"/"+PATH,4_000_000)
        val md=MessageDigest.getInstance("SHA-1");md.update(("blob "+data.size+"\u0000").toByteArray(Charsets.UTF_8));val actual=md.digest(data).joinToString(""){"%02x".format(it.toInt() and 255)}
        check(actual==sha){"Upstream blob checksum mismatch"}
        PackagePolicy.checkDatabase(String(data,Charsets.UTF_8))
        val temp=File.createTempFile("uad_",".json",c.cacheDir);temp.writeBytes(data)
        return commit to temp
    }
    fun commit(c:Context,rev:String,temp:File){
        val final=file(c,rev)
        val part=File(c.filesDir,final.name+".tmp");try{temp.copyTo(part,overwrite=true);check(part.renameTo(final)){"Unable to save database"}}finally{part.delete()}
        check(prefs(c).edit().putString("uadRevision",rev).commit()){"Unable to remember database revision"}
        c.filesDir.listFiles()?.filter{it.name.matches(Regex("uad_[a-f0-9]{40}\\.json"))&&it!=final}?.forEach{it.delete()}
    }
}
